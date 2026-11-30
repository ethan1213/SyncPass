package cl.duoc.syncpass.demo;

import java.time.*;
import cl.duoc.syncpass.proyecto.*;
import cl.duoc.syncpass.taller.*;
import cl.duoc.syncpass.bitacora.BitacoraService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Carga optativa y repetible: conserva proyectos, talleres y material existentes. */
@Component
public class DemoCatalog implements ApplicationRunner {
    private final JdbcTemplate db; private final ProyectoService proyectos; private final TallerService talleres; private final BitacoraService bitacoras; private final Environment env;
    public DemoCatalog(JdbcTemplate db, ProyectoService proyectos, TallerService talleres, BitacoraService bitacoras, Environment env){this.db=db;this.proyectos=proyectos;this.talleres=talleres;this.bitacoras=bitacoras;this.env=env;}
    @Override @Transactional
    public void run(ApplicationArguments args) { if(env.getProperty("SYNCPASS_DEMO_SEED",Boolean.class,false)) cargar(); }
    @Transactional
    public void cargar(){
        var now=ZonedDateTime.now(ZoneId.of("America/Santiago")).withSecond(0).withNano(0);
        var ids=db.queryForList("SELECT id FROM proyectos_comunitarios WHERE title=?",Long.class,"Demostración SyncPass");
        long proyecto;
        if(ids.isEmpty()){
            var p=new Proyecto();p.title="Demostración SyncPass";p.descripcion="Proyecto ficticio para demostrar participación, QR, apuntes, encuestas y recordatorios sin modificar actividades anteriores.";p.area="Comunidad";p.unidadVecinal="Unidad Vecinal Demo";p.fechaInicio=now.minusDays(7).toLocalDate().toString();p.fechaTermino=now.plusDays(30).toLocalDate().toString();p.estado="activo";
            proyecto=proyectos.crear(p).id;
        }else proyecto=ids.getFirst();
        crear(proyecto,"Huerto comunitario · Demo","Durante la sesión ficticia se preparó una compostera y se acordó un calendario vecinal de riego.","Medioambiente",now.minusDays(2),"Objetivo: preparar compost comunitario. Se mezclaron dos partes de hojas secas por una parte de restos vegetales. La humedad debe parecerse a una esponja escurrida. El equipo acordó revisar la mezcla cada semana.");
        crear(proyecto,"Presupuesto familiar en planillas · Demo","Las familias ficticias practicaron un presupuesto y compararon ingresos, gastos y saldo.","Finanzas",now.minusDays(1),"Objetivo: ordenar el presupuesto familiar. En el ejercicio los ingresos fueron 45000 pesos y los gastos 28000 pesos. El saldo disponible fue 17000 pesos. Cada participante acordó registrar sus gastos al finalizar el día.");
        crear(proyecto,"Seguridad digital vecinal · Demo","Próxima sesión ficticia: reconocer mensajes sospechosos y preparar un plan de protección de cuentas. Sirve para inscripción y recordatorios.","Tecnología",now.plusHours(2),null);
        crear(proyecto,"Reciclaje barrial · Demo","Actividad futura ficticia para organizar puntos de reciclaje. La ubicación y geocerca se configuran antes de la prueba física.","Medioambiente",now.plusDays(1),null);
    }
    private void crear(long proyecto,String title,String historia,String area,ZonedDateTime fecha,String texto){
        var ids=db.queryForList("SELECT id FROM talleres WHERE proyecto_id=? AND title=?",Long.class,proyecto,title);
        long id;
        if(ids.isEmpty()){
            var t=new Taller();t.title=title;t.descripcion=historia;t.area=area;t.unidadVecinal="Unidad Vecinal Demo";t.comuna="Santiago";t.direccion="Recinto ficticio de demostración";t.fechaHora=fecha.toOffsetDateTime().toString();t.docenteLider="Coordinación Demo";t.cuposMaximos=30;t.proyectoId=proyecto;
            id=talleres.crear(t).id;
        }else id=ids.getFirst();
        if(texto!=null && db.queryForObject("SELECT COUNT(*) FROM taller_bitacoras WHERE taller_id=?",Integer.class,id)==0) bitacoras.publicar(id,texto,null);
    }
}
