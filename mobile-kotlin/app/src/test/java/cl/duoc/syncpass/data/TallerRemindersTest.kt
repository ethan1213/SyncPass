package cl.duoc.syncpass.data
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class TallerRemindersTest {
 private lateinit var context: Context
 @Before fun setup(){context=ApplicationProvider.getApplicationContext();context.getSharedPreferences("syncpass_reminders",0).edit().clear().commit()}
 private fun workshop(date:String)=TallerDto(10,"Demo",null,null,null,null,"Sala",date,null,10)
 private fun alarms()=JSONArray(context.getSharedPreferences("syncpass_reminders",0).getString("alarms","[]"))
 @Test fun remindersRespectPreferenceAndClearWhenAccountChanges(){
  val future=Instant.now().plusSeconds(10800).toString()
  TallerReminders.sync(context,"A",listOf(workshop(future)),listOf(InscripcionDto(1,10,"pendiente")))
  assertEquals(2,alarms().length())
  TallerReminders.setPreference(context,"30")
  TallerReminders.sync(context,"A",listOf(workshop(future)),listOf(InscripcionDto(1,10,"pendiente")))
  assertEquals(1,alarms().length())
  TallerReminders.sync(context,"B",listOf(workshop(future)),emptyList())
  assertEquals(0,alarms().length())
 }
 @Test fun attendanceAndCancellationRemovePreviousAlarms(){
  val workshops=listOf(workshop(Instant.now().plusSeconds(10800).toString()))
  TallerReminders.sync(context,"A",workshops,listOf(InscripcionDto(1,10,"pendiente")))
  assertEquals(2,alarms().length())
  TallerReminders.sync(context,"A",workshops,listOf(InscripcionDto(1,10,"asistio")))
  assertEquals(0,alarms().length())
 }
 @Test fun changingWorkshopDateReplacesAlarmTime(){
  TallerReminders.sync(context,"A",listOf(workshop(Instant.now().plusSeconds(10800).toString())),listOf(InscripcionDto(1,10,"pendiente")))
  val previous=alarms().getJSONObject(0).getLong("due")
  TallerReminders.sync(context,"A",listOf(workshop(Instant.now().plusSeconds(18000).toString())),listOf(InscripcionDto(1,10,"pendiente")))
  assertTrue(alarms().getJSONObject(0).getLong("due")>previous)
  TallerReminders.clear(context);assertEquals(0,alarms().length())
 }
 @Test fun santiagoTimeDoesNotDependOnDeviceTimezone(){
  assertEquals(Instant.parse("2026-12-01T18:00:00Z"),TallerReminders.startTime("2026-12-01T15:00:00"))
 }
 @Test fun ownerMigrationPreservesLegacyEntryWithoutGuessingOwner(){
  val name="owner-migration-test.db";context.deleteDatabase(name)
  val helper=androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
   androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
    .callback(object: androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(5){
     override fun onCreate(db:androidx.sqlite.db.SupportSQLiteDatabase){db.execSQL("CREATE TABLE ingresos(id TEXT PRIMARY KEY, modo TEXT)");db.execSQL("INSERT INTO ingresos VALUES('legacy','cuenta')")}
     override fun onUpgrade(db:androidx.sqlite.db.SupportSQLiteDatabase,oldVersion:Int,newVersion:Int){}
    }).build())
  try{
   val db=helper.writableDatabase;entryOwnerMigration.migrate(db)
   db.query("SELECT id,ownerSub FROM ingresos").use{cursor->assertTrue(cursor.moveToFirst());assertEquals("legacy",cursor.getString(0));assertTrue(cursor.isNull(1))}
  }finally{helper.close();context.deleteDatabase(name)}
 }
}
