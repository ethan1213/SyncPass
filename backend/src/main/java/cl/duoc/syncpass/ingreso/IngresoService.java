package cl.duoc.syncpass.ingreso;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import cl.duoc.syncpass.common.AttendancePolicy;
import cl.duoc.syncpass.inscripcion.InscripcionService;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ingreso a un taller: el participante declara su presencia al llegar.
 *
 * Es idempotente por (taller, participante). Esa propiedad es la que permite
 * que el telefono reintente sin miedo una asistencia que tomo sin señal: si ya
 * estaba, responde "ya_presente" en vez de duplicar la fila.
 */
@Service
public class IngresoService {

    private final JdbcTemplate db;
    private final InscripcionService inscripciones;
    private final AttendancePolicy policy;

    public IngresoService(JdbcTemplate db, InscripcionService inscripciones, AttendancePolicy policy) {
        this.db = db;
        this.inscripciones = inscripciones;
        this.policy = policy;
    }

    public record Resultado(String estado, String registroId, String participante, boolean invitado) {}

    /** Ingreso sin cuenta: el telefono se identifica con un UUID propio. Sin rol, asi que nunca pasa un taller restringido por rol. */
    @Transactional
    public Resultado comoInvitado(Long tallerId, UUID dispositivoId, String nombre,
                                  Double lat, Double lon, Float precision, Instant capturadoEn) {
        String participante = "guest:" + dispositivoId;
        return registrar(tallerId, participante, participante, true, nombre.trim(), lat, lon, precision,
            dispositivoId.toString(), null, List.of(), capturadoEn);
    }

    /** Ingreso con sesion iniciada: el participante es el sub del token. */
    @Transactional
    public Resultado conCuenta(Long tallerId, String sub, Double lat, Double lon, Float precision,
                               List<String> rolesUsuario, Instant capturadoEn) {
        return registrar(tallerId, sub, sub, false, null, lat, lon, precision, null, sub, rolesUsuario, capturadoEn);
    }

    private Resultado registrar(Long tallerId, String owner, String participante, boolean invitado,
                                String nombreInvitado, Double lat, Double lon, Float precision,
                                String deviceId, String sub, List<String> rolesUsuario, Instant capturadoEn) {
        var sitio = policy.bloquear(tallerId);
        policy.verificarDominio(sitio, sub, rolesUsuario);

        var yaEstaba = db.queryForList(
            "SELECT id FROM registros WHERE tipo='asistencia' AND taller_id=? AND LOWER(participante) IN (?,?)",
            tallerId, participante.toLowerCase(java.util.Locale.ROOT),
            (invitado ? participante : "sp1:" + participante).toLowerCase(java.util.Locale.ROOT));
        if (!yaEstaba.isEmpty()) {
            inscripciones.marcarAsistio(tallerId, sub, deviceId);
            return new Resultado("ya_presente", yaEstaba.get(0).get("id").toString(), participante, invitado);
        }

        policy.verificarCupo(tallerId, sitio);
        policy.verificarUbicacion(sitio, lat, lon, precision);

        String id = UUID.randomUUID().toString();
        var ahora = Timestamp.from(Instant.now());
        var captura = capturadoEn == null ? ahora : Timestamp.from(capturadoEn);
        db.update("""
                  INSERT INTO registros(id,owner,tipo,taller_id,participante,nombre_invitado,
                                        registrado_en,recibido_en,latitud,longitud,precision_metros)
                  VALUES(?,?,?,?,?,?,?,?,?,?,?)
                  """,
            id, owner, "asistencia", tallerId, participante, nombreInvitado, captura, ahora, lat, lon, precision);
        inscripciones.marcarAsistio(tallerId, sub, deviceId);
        return new Resultado("presente", id, participante, invitado);
    }

}
