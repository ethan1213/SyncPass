package cl.duoc.syncpass;

import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:integrity;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa","spring.datasource.password=", "syncpass.issuer=https://cognito-idp.us-east-1.amazonaws.com/test","syncpass.client-id=client"})
@AutoConfigureMockMvc
class AttendanceIntegrityTest {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate db;
    @BeforeEach void reset() { db.update("DELETE FROM registros"); db.update("DELETE FROM talleres"); }
    long workshop(int capacity, String roles) {
        db.update("INSERT INTO talleres(title,descripcion,area,unidad_vecinal,comuna,direccion,fecha_hora,docente_lider,cupos_maximos,roles_permitidos) VALUES('Demo','Demo','Demo','Demo','Demo','Demo','2026-12-01T15:00','Demo',?,?)", capacity, roles);
        return db.queryForObject("SELECT MAX(id) FROM talleres",Long.class);
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor monitor() {
        return jwt().jwt(j->j.subject("monitor-demo").claim("cognito:groups",List.of("monitor"))).authorities(new SimpleGrantedAuthority("ROLE_monitor"));
    }
    String attendance(long id, String sub) throws Exception {
        return json.writeValueAsString(Map.of("registros",List.of(Map.of("id",UUID.randomUUID(),"tipo","asistencia","tallerId",id,"participante","SP1:"+sub,"timestamp",Instant.now().minusSeconds(1)))));
    }
    @Test void batchChecksCapacityAndUpdatesTheParticipantsEnrollment() throws Exception {
        long id=workshop(1,null); String person=UUID.randomUUID().toString();
        mvc.perform(post("/api/sync/batch").with(monitor()).contentType(MediaType.APPLICATION_JSON).content(attendance(id,person))).andExpect(status().isOk());
        assertEquals("asistio",db.queryForObject("SELECT estado FROM inscripcion WHERE taller_id=? AND participante_sub=?",String.class,id,person));
        mvc.perform(post("/api/sync/batch").with(monitor()).contentType(MediaType.APPLICATION_JSON).content(attendance(id,UUID.randomUUID().toString()))).andExpect(status().isConflict());
        mvc.perform(post("/api/sync/batch").with(monitor()).contentType(MediaType.APPLICATION_JSON).content(attendance(id,person))).andExpect(status().isOk());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM registros",Integer.class));
    }
    @Test void staffRoleCannotBeUsedAsTheScannedParticipantsRole() throws Exception {
        long id=workshop(5,"monitor");
        mvc.perform(post("/api/sync/batch").with(monitor()).contentType(MediaType.APPLICATION_JSON).content(attendance(id,UUID.randomUUID().toString()))).andExpect(status().isForbidden());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM registros",Integer.class));
    }
    @Test void offlineCaptureTimeIsPreservedAndFutureTimeRejected() throws Exception {
        long id=workshop(5,null); Instant captured=Instant.now().minusSeconds(3600);
        var auth=jwt().jwt(j->j.subject("persona-demo")).authorities(new SimpleGrantedAuthority("ROLE_participante"));
        mvc.perform(post("/api/eventos/"+id+"/ingreso/cuenta").with(auth).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("capturadoEn",captured)))).andExpect(status().isOk());
        var times=db.queryForMap("SELECT registrado_en,recibido_en FROM registros WHERE taller_id=?",id);
        Instant registered=db.queryForObject("SELECT registrado_en FROM registros WHERE taller_id=?",(rs,n)->rs.getTimestamp(1).toInstant(),id);
        assertEquals(captured.getEpochSecond(),registered.getEpochSecond());
        mvc.perform(post("/api/eventos/"+id+"/ingreso/cuenta").with(auth).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("capturadoEn",Instant.now().plusSeconds(3600))))).andExpect(status().isBadRequest());
    }
}
