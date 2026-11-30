package cl.duoc.syncpass;
import java.time.*;
import java.util.*;
import cl.duoc.syncpass.notificacion.NotificacionService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:notifications;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","syncpass.issuer=https://cognito-idp.us-east-1.amazonaws.com/test","syncpass.client-id=client"})
@AutoConfigureMockMvc
class NotificacionTest {
 @Autowired MockMvc mvc; @Autowired JdbcTemplate db; @Autowired NotificacionService service;
 @Autowired cl.duoc.syncpass.demo.DemoCatalog demo;
 @BeforeEach void reset(){db.update("DELETE FROM registros");db.update("DELETE FROM talleres");}
 org.springframework.test.web.servlet.request.RequestPostProcessor account(String sub){return jwt().jwt(j->j.subject(sub)).authorities(new SimpleGrantedAuthority("ROLE_participante"));}
 long workshop(){
  db.update("INSERT INTO talleres(title,descripcion,area,unidad_vecinal,comuna,direccion,fecha_hora,docente_lider,cupos_maximos) VALUES('Demo','Demo','Demo','Demo','Demo','Sala',?,'Demo',10)",Instant.now().plusSeconds(1200).toString());
  return db.queryForObject("SELECT MAX(id) FROM talleres",Long.class);
 }
 @Test void inboxIsPrivateIdempotentAndReadStatePersists() throws Exception {
  long taller=workshop();
  mvc.perform(post("/api/eventos/"+taller+"/inscripcion").with(account("A"))).andExpect(status().isOk());
  var notices=service.listar("A"); assertTrue(notices.size()>=2);
  assertEquals(notices.size(),service.listar("A").size());
  assertTrue(service.listar("B").isEmpty());
  String id=notices.getFirst().id();
  mvc.perform(put("/api/notificaciones/"+id+"/leida").with(account("B"))).andExpect(status().isNotFound());
  mvc.perform(put("/api/notificaciones/"+id+"/leida").with(account("A"))).andExpect(status().isNoContent());
  assertTrue(service.listar("A").stream().filter(n->n.id().equals(id)).findFirst().orElseThrow().leida());
  mvc.perform(get("/api/notificaciones")).andExpect(status().isUnauthorized());
 }
 @Test void changingScheduleOrCancellationInvalidatesReminders() throws Exception {
  long taller=workshop();mvc.perform(post("/api/eventos/"+taller+"/inscripcion").with(account("A")));
  assertTrue(service.listar("A").stream().anyMatch(n->n.tipo().startsWith("recordatorio_")));
  db.update("UPDATE talleres SET fecha_hora=? WHERE id=?",Instant.now().plusSeconds(10800).toString(),taller);
  assertFalse(service.listar("A").stream().anyMatch(n->n.tipo().startsWith("recordatorio_")));
  db.update("UPDATE inscripcion SET estado='cancelada' WHERE taller_id=?",taller);
  assertFalse(service.listar("A").stream().anyMatch(n->n.tipo().startsWith("recordatorio_")));
 }
 @Test void santiagoTimeIsIndependentOfServerTimezone(){
  assertEquals(Instant.parse("2026-12-01T18:00:00Z"),NotificacionService.inicio("2026-12-01T15:00:00"));
 }
 @Test void concurrentEnrollmentsProduceOneRow() throws Exception {
  long taller=workshop();var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
  try {
   var tasks=java.util.stream.IntStream.range(0,2).mapToObj(n->executor.submit(()->{try{return mvc.perform(post("/api/eventos/"+taller+"/inscripcion").with(account("A"))).andReturn().getResponse().getStatus();}catch(Exception ex){throw new RuntimeException(ex);}})).toList();
   for(var task:tasks) assertEquals(200,task.get());
   assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM inscripcion WHERE taller_id=? AND participante_sub='A'",Integer.class,taller));
  } finally {executor.shutdownNow();}
 }
 @Test void demoCatalogIsRepeatableAndKeepsPublishedMaterial(){
  demo.cargar();demo.cargar();
  assertEquals(4,db.queryForObject("SELECT COUNT(*) FROM talleres WHERE title LIKE '%Demo'",Integer.class));
  assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM taller_bitacoras",Integer.class));
 }
 @Test void cancellationCanBeReversedWithoutDuplicatingEnrollment() throws Exception {
  long taller=workshop();
  mvc.perform(post("/api/eventos/"+taller+"/inscripcion").with(account("A"))).andExpect(status().isOk());
  mvc.perform(delete("/api/eventos/"+taller+"/inscripcion").with(account("A"))).andExpect(status().isNoContent());
  assertEquals("cancelada",db.queryForObject("SELECT estado FROM inscripcion WHERE taller_id=?",String.class,taller));
  mvc.perform(post("/api/eventos/"+taller+"/inscripcion").with(account("A"))).andExpect(status().isOk());
  assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM inscripcion WHERE taller_id=?",Integer.class,taller));
  assertEquals("pendiente",db.queryForObject("SELECT estado FROM inscripcion WHERE taller_id=?",String.class,taller));
 }
}
