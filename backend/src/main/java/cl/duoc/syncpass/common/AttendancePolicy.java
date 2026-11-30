package cl.duoc.syncpass.common;

import java.util.List;
import java.util.Map;
import cl.duoc.syncpass.perfil.UsuarioZonaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Reglas compartidas por ingreso propio, preinscripción y acreditación del equipo. */
@Service
public class AttendancePolicy {
    private final JdbcTemplate db;
    private final UsuarioZonaRepository zonas;
    public AttendancePolicy(JdbcTemplate db, UsuarioZonaRepository zonas) {
        this.db = db; this.zonas = zonas;
    }
    public Map<String, Object> bloquear(Long tallerId) {
        var filas = db.queryForList("SELECT cupos_maximos,latitud,longitud,radio_metros,roles_permitidos,zona_restringida FROM talleres WHERE id=? FOR UPDATE", tallerId);
        if (filas.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Taller no encontrado");
        return filas.getFirst();
    }
    public void verificarCupo(Long tallerId, Map<String, Object> sitio) {
        if (contarAsistencias(tallerId) >= ((Number) sitio.get("cupos_maximos")).intValue())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No quedan cupos en este taller");
    }
    public int contarAsistencias(Long tallerId) {
        Integer total = db.queryForObject(
            "SELECT COUNT(*) FROM registros WHERE tipo='asistencia' AND taller_id=?", Integer.class, tallerId);
        return total == null ? 0 : total;
    }

    /**
     * Dominio del taller: si exige rol, el usuario debe tener al menos uno de los
     * permitidos (un invitado no tiene ninguno, asi que queda excluido siempre).
     * Si exige zona, la cuenta debe tener esa misma zona declarada en usuario_zona
     * (un invitado tampoco tiene fila ahi, asi que tambien queda excluido).
     */
    public void verificarDominio(java.util.Map<String, Object> sitio, String sub, List<String> rolesUsuario) {
        String rolesPermitidos = (String) sitio.get("roles_permitidos");
        if (rolesPermitidos != null && !rolesPermitidos.isBlank()) {
            var permitidos = java.util.Arrays.stream(rolesPermitidos.split(",")).map(String::trim).toList();
            boolean ok = rolesUsuario.stream().anyMatch(permitidos::contains);
            if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Este taller es solo para: " + rolesPermitidos);
        }
        String zonaRestringida = (String) sitio.get("zona_restringida");
        if (zonaRestringida != null && !zonaRestringida.isBlank()) {
            String zonaUsuario = sub == null ? null : zonas.findById(sub).map(z -> z.zona).orElse(null);
            if (zonaUsuario == null || !zonaUsuario.equalsIgnoreCase(zonaRestringida))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Este taller es solo para la zona: " + zonaRestringida);
        }
    }

    /** Traduce el veredicto de la geocerca al codigo HTTP que espera el cliente. */
    public void verificarUbicacion(java.util.Map<String, Object> sitio, Double lat, Double lon, Float precision) {
        var sitioLat = sitio.get("latitud") == null ? null : ((Number) sitio.get("latitud")).doubleValue();
        var sitioLon = sitio.get("longitud") == null ? null : ((Number) sitio.get("longitud")).doubleValue();
        var radio = sitio.get("radio_metros") == null ? null : ((Number) sitio.get("radio_metros")).doubleValue();
        switch (GeoFence.evaluar(sitioLat, sitioLon, radio, lat, lon, precision)) {
            case FALTA_UBICACION -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Se requiere ubicación GPS para este taller");
            case FUERA_DE_RADIO -> throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Fuera del radio del taller o ubicación imprecisa");
            case ACEPTADA -> { }
        }
    }
}
