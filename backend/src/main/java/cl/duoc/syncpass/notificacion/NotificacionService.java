package cl.duoc.syncpass.notificacion;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Bandeja persistente por cuenta. Se actualiza al consultarla, sin afirmar entrega push. */
@Service
public class NotificacionService {
    private final JdbcTemplate db;
    public NotificacionService(JdbcTemplate db) { this.db=db; }
    public record Aviso(String id, long tallerId, String tipo, String titulo, String mensaje, Instant programadaEn, boolean leida) {}
    public static Instant inicio(String fecha) {
        try { return OffsetDateTime.parse(fecha).toInstant(); }
        catch (java.time.format.DateTimeParseException ex) {
            return LocalDateTime.parse(fecha).atZone(ZoneId.of("America/Santiago")).toInstant();
        }
    }
    public List<Aviso> listar(String owner) {
        var ahora=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        var talleres=db.queryForList("SELECT t.id,t.title,t.fecha_hora,t.direccion,i.estado,i.creado_en FROM talleres t JOIN inscripcion i ON i.taller_id=t.id WHERE i.participante_sub=? ORDER BY t.id",owner);
        for(var t:talleres) {
            long id=((Number)t.get("id")).longValue();
            String fecha=(String)t.get("fecha_hora");
            // Un cambio de fecha invalida recordatorios anteriores, incluso si aún no se leyeron.
            db.update("DELETE FROM notificacion WHERE owner=? AND taller_id=? AND tipo LIKE 'recordatorio_%' AND horario<>?",owner,id,fecha);
            if (!"pendiente".equals(t.get("estado"))) {
                db.update("DELETE FROM notificacion WHERE owner=? AND taller_id=? AND tipo LIKE 'recordatorio_%'",owner,id);
                continue;
            }
            String title=(String)t.get("title");
            guardar(owner,id,"inscripcion",fecha,"Inscripción confirmada",title+" · "+fecha+" · "+t.get("direccion"),ahora);
            try {
                Instant start=inicio(fecha);
                if(!start.isAfter(ahora)) continue;
                for(int minutes:List.of(60,30)) {
                    Instant due=start.minusSeconds(minutes*60L);
                    if(!due.isAfter(ahora)) guardar(owner,id,"recordatorio_"+minutes,fecha,"Tu taller comienza pronto",title+" comienza en menos de "+minutes+" minutos. "+t.get("direccion"),due);
                }
            } catch(java.time.DateTimeException ex) {
                // El catálogo legado puede incluir fechas no interpretables; no inventar un horario.
            }
        }
        return db.query("SELECT id,taller_id,tipo,titulo,mensaje,programada_en,leida FROM notificacion WHERE owner=? AND programada_en<=? ORDER BY programada_en DESC,id LIMIT 100",
            (rs,n)->new Aviso(rs.getString(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getTimestamp(6).toInstant(),rs.getBoolean(7)),owner,Timestamp.from(ahora));
    }
    private void guardar(String owner,long taller,String tipo,String fecha,String titulo,String mensaje,Instant due) {
        try {
            db.update("INSERT INTO notificacion(id,owner,taller_id,tipo,horario,titulo,mensaje,programada_en) SELECT ?,?,?,?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM notificacion WHERE owner=? AND taller_id=? AND tipo=? AND horario=?)",
                UUID.randomUUID().toString(),owner,taller,tipo,fecha,titulo,mensaje,Timestamp.from(due),owner,taller,tipo,fecha);
        } catch(DuplicateKeyException ex) { /* Consulta concurrente: ya existe el mismo aviso. */ }
    }
    public void leer(String owner,String id) {
        if(db.update("UPDATE notificacion SET leida=TRUE WHERE id=? AND owner=?",id,owner)==0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Aviso no encontrado");
    }
}
