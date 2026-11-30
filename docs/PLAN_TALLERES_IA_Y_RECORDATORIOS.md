# SyncPass · Plan de talleres, IA y recordatorios

**Punto de partida del 27 de noviembre de 2026 · America/Santiago**

Este documento sirve para retomar el trabajo en una conversación nueva. Las fases y decisiones que siguen son propuestas pendientes de implementación, salvo las comprobaciones de la primera sección.

## Estado comprobado

- El API Gateway respondió con estado `UP`. El catálogo público devolvió tres talleres. «Emprendimiento local» (#2) y «Bienestar y salud digital» (#3) tienen un resumen disponible. «aaa» (#4) carece de bitácora y ya tiene una asistencia, por lo que conviene conservarlo hasta que se decida qué hacer con ese registro. [Salud de la API](https://hluamat8vg.execute-api.us-east-1.amazonaws.com/actuator/health)
- El cierre anterior confirmó una marcación del taller #3 en el Samsung y un único registro en la API tras volver a leer el QR. También comprobó que un apunte pasó de Room a «Confirmados en la nube». La web permite abrir el QR desde la gestión de talleres y navegar a los talleres de un proyecto. [Gestión del taller #3](https://web-react-nu-nine.vercel.app/talleres/3/gestion)
- El manifiesto Android ya declara `POST_NOTIFICATIONS`. La revisión del código no encontró un flujo de altas de dispositivos, entrega push ni planificación de recordatorios.
- La bitácora ya publica texto, prepara resúmenes y responde con citas. La última revisión de EC2 indicó que `GEMINI_API_KEY` estaba pendiente. Un resumen publicado o una respuesta extractiva por sí solos no certifican que Gemini esté operativo.
- La rama de trabajo es `feature/bitacora-innovacion`, con el commit `52b2899` como punto de partida verificado. Había cambios locales de pruebas ajenos a este plan. En esta conversación se preparó el plan y se revisó el catálogo, sin añadir talleres a producción.

## 1. Completar el catálogo y distinguir los estados

**Prioridad P0.** Crear cuatro actividades rotuladas como demostraciones en un proyecto específico. Usar recintos y nombres de coordinación ficticios. Las fechas relativas se calculan el día de la prueba, con horario de Santiago.

| Taller | Historia y material | Flujo que demuestra |
|---|---|---|
| Huerto comunitario | Sesión pasada. Participantes revisaron compost, humedad y siembra. Bitácora de cuatro fragmentos y resumen publicado. | Preguntar por la proporción 2:1 y comprobar la cita. |
| Presupuesto familiar en planillas | Sesión pasada. Ingresos simulados de $45.000, gastos de $28.000 y saldo de $17.000. Acta y resumen. | Preguntar por el saldo y luego por compost. La segunda pregunta debe reconocer que el tema no consta en esta bitácora. |
| Seguridad digital vecinal | Sesión futura sin geocerca. Ficha completa, cupos, QR y contenido introductorio. Fecha con margen para probar 60 y 30 minutos. | Publicación desde el PC, inscripción, avisos, asistencia y publicación posterior del resumen. |
| Reciclaje barrial | Sesión futura. Sin bitácora inicial y con datos ficticios. Geocerca opcional configurada en el lugar de prueba. | QR y GPS cuando se habilite la geocerca. Encuesta disponible aunque todavía falte la bitácora. |

- Completar título, historia breve, proyecto, unidad vecinal, comuna, dirección, coordinación, fecha, hora y cupos. Las actas de sesiones pasadas deben incluir objetivo, actividad, hallazgos y próximos pasos. Usar materiales de demostración para la prueba de audio o video.
- Mantener separados **publicado**, **inscrito** y **presente**. Crear un taller lo hace visible a su público autorizado. La persona inscrita recibe la confirmación y los recordatorios. La presencia cambia al registrar asistencia mediante QR. Para un anuncio de «nuevo taller», definir destinatarios explícitos del proyecto y respetar sus preferencias de avisos.
- Probar con la cuenta A de gestión y otra cuenta B de participante. B debe ver el taller al actualizar el catálogo Android, inscribirse y verlo en sus talleres. Revisar el mismo taller en la web y en la API con su ID.
- Reutilizar el mantenedor y la API. Si se necesita una carga repetible, hacerla idempotente y limitarla al proyecto demo. Conservar talleres existentes y sus registros.

## 2. Activar y verificar Gemini

**Prioridad P0.** Verificar en EC2 si la clave existe sin imprimirla, identificar un modelo habilitado en la cuenta y configurar `GEMINI_API_KEY` y `GEMINI_MODEL` solo en el servidor. Confirmar mediante una respuesta real del proveedor. La clave queda fuera de Git, Vercel y APK.

1. Subir un audio o video corto de demostración con consentimiento. Conservar el límite actual de 4 MB en esta entrega. Comprobar que la transcripción entre al editor y sea revisable. Dejar una entrada manual disponible si falla la transcripción.
2. Separar **borrador**, **revisión** y **publicación**. Un resumen generado debe seguir siendo editable hasta que el coordinador lo publique. La publicación debe aparecer en React y Compose sin volver a subir el material.
3. Verificar una pregunta literal, una paráfrasis, un saludo y una pregunta sin respaldo. Usar contenido exclusivo de cada taller para confirmar el aislamiento. La respuesta debe citar el fragmento del taller activo. Si falta evidencia, debe decirlo.
4. Probar timeout, cuota y credencial ausente. Registrar en el servidor el taller, tipo de operación, origen `gemini` o `extractivo`, tiempos y resultado. Omitir claves y contenido sensible de los registros técnicos. Explicar el modo de respaldo en la interfaz de gestión.
5. Guardar evidencias de una transcripción real, un resumen publicado y una respuesta con cita mostrada en el Samsung. Una prueba con proveedor simulado cubre el contrato, mientras la validación del proveedor requiere una llamada real. [Gemini y procesamiento de video](https://ai.google.dev/gemini-api/docs/video-understanding)

## 3. Avisar al inscribirse y recordar 60 o 30 minutos antes

**Prioridad P0.** Primera entrega con notificaciones dentro de SyncPass y push para Android. Propuesta inicial de preferencias: 30 minutos por defecto, con opciones de 60 minutos, ambos o desactivar. El correo queda como canal adicional después de validar el flujo principal.

| Evento | Quién recibe | Qué muestra y qué hace |
|---|---|---|
| Se publica un taller | Personas autorizadas del proyecto que aceptaron avisos de talleres nuevos | Nombre, día, hora y enlace a la ficha. La inscripción requiere confirmación. |
| Se confirma una inscripción | La persona inscrita | «Inscripción confirmada», fecha y hora local, lugar y enlace al taller. |
| Faltan 60 o 30 minutos | Personas con inscripción activa y esa preferencia | Nombre, hora y lugar. Al tocar el aviso se abre la ficha del taller correspondiente. |
| Se mueve o cancela un taller | Personas con inscripción activa | Avisar el cambio, reemplazar los recordatorios anteriores y mostrar el nuevo estado. |
| Se publica un resumen | Personas inscritas o presentes, según la preferencia del taller | Abrir «Resumen y preguntas» cuando la publicación esté disponible. |

### Datos y procesamiento

- Usar `Instant` en Java y `timestamptz` para la fecha de inicio canónica en PostgreSQL, con una zona IANA asociada. La UI sigue mostrando `America/Santiago`. Migrar el `fecha_hora` actual con compatibilidad de lectura y revisar ejemplos de horario de verano antes de retirar el campo anterior.
- Planificar desde Spring Boot al confirmar inscripción. Escribir la notificación y la tarea pendiente en la misma transacción que el cambio de estado. Guardar propietario, taller, tipo, fecha programada, canal, estado, intentos y una clave de idempotencia estable. Usar reintentos acotados. Revalidar inscripción, versión del horario y cancelación justo antes de enviar.
- Exponer una bandeja autenticada de notificaciones con paginación, contador y «marcar como leída». El backend filtra por el usuario extraído de Cognito. El contacto o token de dispositivo se vincula solo con su cuenta, se actualiza al rotar y se retira al cerrar sesión o cuando quede inválido. En Android solicitar permiso contextual y abrir la ficha desde la notificación. [Firebase Cloud Messaging para Android](https://firebase.google.com/docs/cloud-messaging/android/get-started)
- En local y durante la primera prueba del laboratorio, un proceso programado puede consumir la cola persistente mientras la EC2 esté activa. Si el requisito incluye avisos con el laboratorio detenido, usar un ejecutor independiente con acceso autorizado a PostgreSQL, por ejemplo EventBridge Scheduler con Lambda si la cuenta y los permisos lo admiten. El destino debe procesar o enviar el aviso por sí mismo para que la caída de EC2 no lo deje pendiente. Confirmar antes que el entorno permite ese despliegue y validar el escenario apagando la API en un entorno de prueba. [Amazon EventBridge Scheduler](https://docs.aws.amazon.com/scheduler/latest/UserGuide/what-is-scheduler.html)
- Diseñar la entrega para tolerar duplicados de transporte y retrasos del dispositivo. La bandeja conserva el aviso aunque Android rechace el permiso. Evitar prometer el minuto exacto cuando el teléfono está sin red o aplica restricciones de batería. Si se agrega un recordatorio local sin conexión, programarlo solo después de sincronizar una inscripción y cancelarlo al recibir cambios. [Programación de alarmas de Android](https://developer.android.com/develop/background-work/services/alarms)

## 4. Mejoras de experiencia y del flujo completo

- **P1 · Web.** Agregar accesos «Ver talleres y QR», «Publicar», «Ver inscripciones» y «Notificaciones» dentro de la gestión según el rol. Mantener «Mostrar QR» visible, con QR grande y descarga. Mostrar horario y estado de la bitácora en las tarjetas.
- **P1 · Android.** Destacar «Mis próximos talleres», fecha, lugar, aviso activo y estado de inscripción. Mantener «Escanear QR del taller», «Mostrar QR del taller» y «Acreditar participante» como acciones distintas. Conservar la lectura desde imagen si la cámara falla.
- **P1 · Datos y permisos.** Comprobar que las encuestas sigan sin mostrar identificadores, que los apuntes solo se lean con la cuenta dueña y que los registros locales sobrevivan al reinicio. No apagar el hotspot del Samsung para las pruebas de desconexión. Simular fallos de red con un emulador o un servidor de prueba.
- **P2 · Operación.** Incorporar estado de envíos y fallas para coordinación, calendario descargable, correo optativo y archivo de grabaciones mayores solo después de cerrar y documentar el alcance P0.

## 5. Orden de trabajo y criterios de entrega

1. **Base y datos.** Revisar Git, AWS y la API. Crear el proyecto demo y los cuatro talleres. Verificar IDs, fichas, QR, bitácoras y respuestas HTTP coherentes. Usar cuentas distintas para creación y consulta.
2. **IA.** Activar el proveedor, probar audio y video de muestra, publicar un resumen revisado y hacer preguntas cruzadas entre talleres. Confirmar que web y Android leen la misma revisión.
3. **Avisos.** Probar la cola con reloj fijo y avisos adelantados de 60 y 30 minutos. En vivo, usar un taller futuro de demostración, registrar timestamps programados y de recepción, y abrir cada aviso en el Samsung. Simular doble inscripción, cambio de horario, cancelación, dispositivo sin red y permiso denegado.
4. **Asistencia y sincronización.** Leer el QR web con la cuenta participante. Verificar en su panel «Ya asististe» y una sola marcación en gestión. Probar lectura duplicada, GPS autorizado y denegado cuando corresponda, y guardar un apunte que pase de Room a PostgreSQL. Confirmar por separado que el administrador ve resultados de encuestas sin identidad.
5. **Cierre.** Ejecutar Maven, Vitest con cobertura y Gradle con JaCoCo. Registrar por separado pruebas automatizadas, observaciones en el Samsung y servicios externos. Si se publica, verificar la versión en Vercel y EC2 y generar APK y AAB con la firma existente. Adjuntar evidencia de recepción push, transcripción real y sincronización entre cuentas.

Se considera terminado cuando una persona distinta de quien crea el taller puede recibir la confirmación y el recordatorio que eligió, entrar al taller desde la notificación, marcar asistencia por QR sin duplicar, sincronizar un apunte y consultar el resumen publicado con una cita válida. Si el ejecutor solo funciona con el laboratorio activo, la prueba de avisos con EC2 detenida queda registrada como pendiente.

## Mensaje para la nueva conversación

> Continúa SyncPass desde `docs/PLAN_TALLERES_IA_Y_RECORDATORIOS.md`. Usa la rama `feature/bitacora-innovacion` y revisa el estado antes de tocar los cambios locales. Empieza por P0: catálogo demo, Gemini verificado en EC2 y avisos de inscripción y recordatorios a 60 o 30 minutos. Prueba en Vercel, API Gateway y Samsung con dos cuentas. Mantén el hotspot del Samsung activo y conserva los datos existentes. Publica únicamente cambios verificados y deja claros los bloqueos reales.
