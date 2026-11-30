package cl.duoc.syncpass.sync;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import cl.duoc.syncpass.common.AttendancePolicy;
import cl.duoc.syncpass.inscripcion.InscripcionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Recibe el lote que el telefono acumulo sin señal.
 *
 * El identificador de cada registro lo genera el telefono (UUID) y es la clave
 * primaria en la base: por eso reenviar el mismo lote no duplica nada, que es
 * justo lo que ocurre cuando la conexion se corta a mitad del envio.
 */
@Service
public class SyncService {

    private static final Set<String> GESTION = Set.of("admin", "coordinador", "monitor");
    private static final String QR_PARTICIPANTE = "(?i)SP1:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    private final JdbcTemplate db;

    private final AttendancePolicy policy;
    private final InscripcionService inscripciones;

    public SyncService(JdbcTemplate db, AttendancePolicy policy, InscripcionService inscripciones) {
        this.db = db;
        this.policy = policy;
        this.inscripciones = inscripciones;
    }

    public record Registro(@NotNull UUID id,
                           @NotBlank @Pattern(regexp = "asistencia|encuesta|apunte") String tipo,
                           @NotNull @Positive Long tallerId,
                           @Size(max = 100) String participante,
                           @Min(1) @Max(5) Integer rating,
                           @Size(max = 2000) String comentario,
                           @Size(max = 30) String utilidad,
                           @NotNull @PastOrPresent Instant timestamp,
                           @DecimalMin("-90.0") @DecimalMax("90.0") Double latitud,
                           @DecimalMin("-180.0") @DecimalMax("180.0") Double longitud,
                           @DecimalMin("0.0") Float precisionMetros) {}

    public record Lote(@NotNull @Size(min = 1, max = 100) List<@Valid Registro> registros) {}

    /**
     * @param sub    identidad del token: queda como dueño del registro.
     * @param grupos grupos de Cognito del token.
     * @return ids aceptados, para que el telefono borre esas filas de su cola.
     */
    @Transactional
    public List<String> recibir(Lote lote, String sub, List<String> grupos) {
        boolean esGestion = grupos.stream().anyMatch(GESTION::contains);
        var aceptados = new ArrayList<String>();

        for (var registro : lote.registros()) {
            if (registro.tipo().equals("asistencia") && !esGestion)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Solo el equipo puede acreditar asistencia por QR");

            if (registro.tipo().equals("encuesta") && registro.rating() == null)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta calificación");
            if (registro.tipo().equals("apunte") && (registro.comentario() == null || registro.comentario().isBlank()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El apunte está vacío");

            if (yaRecibido(registro, sub)) {
                aceptados.add(registro.id().toString());
                continue;
            }

            if (registro.tipo().equals("asistencia") && yaAcreditada(registro)) {
                inscripciones.marcarAsistio(registro.tallerId(), UUID.fromString(registro.participante().substring(4)).toString(), null);
                aceptados.add(registro.id().toString());
                continue;
            }

            if (registro.tipo().equals("asistencia")) validarAsistencia(registro, sub, grupos);

            String participante = switch (registro.tipo()) {
                case "encuesta" -> sub;
                case "apunte" -> registro.id().toString();
                default -> registro.participante();
            };
            if (participante == null || participante.isBlank())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta participante");

            insertar(registro, sub, participante);
            if (registro.tipo().equals("asistencia"))
                inscripciones.marcarAsistio(registro.tallerId(), UUID.fromString(participante.substring(4)).toString(), null);
            aceptados.add(registro.id().toString());
        }
        return aceptados;
    }

    public record Apunte(String id, String texto) {}
    public record Marcacion(String id, Instant fecha, String invitado) {}
    public record Frecuencia(String valor, long total) {}
    public record ResultadosEncuesta(long total, List<Frecuencia> calificaciones,
                                      List<Frecuencia> utilidad, List<String> comentarios) {}

    @Transactional(readOnly = true)
    public List<Marcacion> marcaciones(long tallerId) {
        return db.query("""
            SELECT id, registrado_en, nombre_invitado FROM registros
            WHERE taller_id=? AND tipo='asistencia'
            ORDER BY registrado_en DESC, id
            """, (fila, indice) -> new Marcacion(fila.getString(1),
                fila.getTimestamp(2).toInstant(), fila.getString(3)), tallerId);
    }

    @Transactional(readOnly = true)
    public ResultadosEncuesta encuestas(long tallerId) {
        var calificaciones = db.query("""
            SELECT rating, COUNT(*) FROM registros
            WHERE taller_id=? AND tipo='encuesta'
            GROUP BY rating ORDER BY rating DESC
            """, (fila, indice) -> new Frecuencia(fila.getString(1), fila.getLong(2)), tallerId);
        var utilidad = db.query("""
            SELECT utilidad, COUNT(*) FROM registros
            WHERE taller_id=? AND tipo='encuesta' AND utilidad IS NOT NULL
            GROUP BY utilidad ORDER BY utilidad
            """, (fila, indice) -> new Frecuencia(fila.getString(1), fila.getLong(2)), tallerId);
        var comentarios = db.queryForList("""
            SELECT comentario FROM registros
            WHERE taller_id=? AND tipo='encuesta' AND TRIM(comentario)<>''
            ORDER BY comentario
            """, String.class, tallerId);
        return new ResultadosEncuesta(calificaciones.stream().mapToLong(Frecuencia::total).sum(),
            calificaciones, utilidad, comentarios);
    }

    @Transactional(readOnly = true)
    public List<Apunte> apuntes(long tallerId, String owner) {
        return db.query("""
            SELECT id, comentario FROM registros
            WHERE tipo='apunte' AND taller_id=? AND owner=?
            ORDER BY registrado_en DESC, id
            """, (fila, indice) -> new Apunte(fila.getString("id"), fila.getString("comentario")),
            tallerId, owner);
    }

    /** Reenvio del mismo registro: se acepta si es del mismo dueño, se rechaza si no. */
    private boolean yaRecibido(Registro registro, String sub) {
        var previo = db.queryForList("SELECT owner FROM registros WHERE id=?", registro.id().toString());
        if (previo.isEmpty()) return false;
        if (!sub.equals(previo.get(0).get("owner")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese registro pertenece a otra cuenta");
        return true;
    }

    /** La misma persona puede haber entrado con su cuenta o haber mostrado su QR al equipo. */
    private boolean yaAcreditada(Registro registro) {
        if (registro.participante() == null || !registro.participante().matches(QR_PARTICIPANTE)) return false;
        db.queryForList("SELECT id FROM talleres WHERE id=? FOR UPDATE", Long.class, registro.tallerId());
        String participante = UUID.fromString(registro.participante().substring(4)).toString();
        return !db.queryForList("""
            SELECT id FROM registros
             WHERE tipo='asistencia' AND taller_id=? AND LOWER(participante) IN (?,?)
            """, registro.tallerId(), "sp1:" + participante, participante).isEmpty();
    }

    private void validarAsistencia(Registro registro, String actorSub, List<String> grupos) {
        if (registro.participante() == null || !registro.participante().matches(QR_PARTICIPANTE))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "QR SyncPass inválido");
        var sitio = policy.bloquear(registro.tallerId());
        String participanteSub = UUID.fromString(registro.participante().substring(4)).toString();
        // Los roles del monitor no son los roles de la persona acreditada.
        // Si no hay token de esa persona, no se presume que cumple un rol restringido.
        policy.verificarDominio(sitio, participanteSub,
            participanteSub.equals(actorSub) ? grupos : List.of());
        policy.verificarCupo(registro.tallerId(), sitio);
        policy.verificarUbicacion(sitio, registro.latitud(), registro.longitud(), registro.precisionMetros());
    }

    private void insertar(Registro r, String owner, String participante) {
        db.update("""
                  INSERT INTO registros(id,owner,tipo,taller_id,participante,rating,comentario,utilidad,
                                        registrado_en,recibido_en,latitud,longitud,precision_metros)
                  VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
                  """,
            r.id().toString(), owner, r.tipo(), r.tallerId(), participante, r.rating(), r.comentario(),
            r.utilidad(), Timestamp.from(r.timestamp()), Timestamp.from(Instant.now()),
            r.latitud(), r.longitud(), r.precisionMetros());
    }

    /** Asistentes por taller para el panel de quorum en vivo. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> quorum() {
        return db.queryForList("""
                               SELECT t.id, COUNT(r.id) AS asistentes
                                 FROM talleres t
                                 LEFT JOIN registros r ON r.taller_id = t.id AND r.tipo = 'asistencia'
                                GROUP BY t.id
                                ORDER BY t.id
                               """);
    }
}
