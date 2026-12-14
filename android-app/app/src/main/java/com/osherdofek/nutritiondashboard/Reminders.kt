package com.osherdofek.nutritiondashboard

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

internal enum class Reminder(val label: String, val body: String, val hour: Int) {
    Weigh("שקילת בוקר","אפשר לרשום את משקל הבוקר ביומן.",7),
    Meal("רישום ארוחות","זמן לעדכן את הארוחות והשתייה.",13),
    Goals("בדיקת יעדי תזונה","פתח את היומן כדי לבדוק את ההתקדמות ליעד היומי.",17),
    Summary("סיכום ערב","אפשר להשלים את רישום היום ולעיין בסיכום.",21)
}

internal data class ReminderSetting(val enabled: Boolean, val hour: Int, val minute: Int)

internal object Reminders {
    private const val CHANNEL = "nutrition.reminders"
    private fun prefs(context: Context) = context.getSharedPreferences("reminders",Context.MODE_PRIVATE)
    fun get(context: Context, reminder: Reminder): ReminderSetting {
        val p=prefs(context)
        return ReminderSetting(p.getBoolean(reminder.name,false),p.getInt(reminder.name+"hour",reminder.hour),
            p.getInt(reminder.name+"minute",0))
    }
    fun set(context: Context, reminder: Reminder, setting: ReminderSetting) {
        prefs(context).edit().putBoolean(reminder.name,setting.enabled)
            .putInt(reminder.name+"hour",setting.hour).putInt(reminder.name+"minute",setting.minute).apply()
        if(setting.enabled) schedule(context,reminder,setting,ExistingWorkPolicy.REPLACE)
        else WorkManager.getInstance(context).cancelUniqueWork(name(reminder))
    }
    private fun name(reminder: Reminder) = "nutrition.reminder."+reminder.name
    fun schedule(context: Context, reminder: Reminder, setting: ReminderSetting, policy: ExistingWorkPolicy) {
        val now=ZonedDateTime.now(ZoneId.systemDefault())
        val todayTime=now.toLocalDate().atTime(setting.hour,setting.minute).atZone(now.zone)
        val next=if(todayTime>now) todayTime
            else now.toLocalDate().plusDays(1).atTime(setting.hour,setting.minute).atZone(now.zone)
        val work=OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(Duration.between(now,next).toMillis(),TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("type" to reminder.name,"hour" to setting.hour,"minute" to setting.minute)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(name(reminder),policy,work)
    }
    fun permitted(context: Context) = (Build.VERSION.SDK_INT<33 ||
        ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun notify(context: Context, reminder: Reminder, body: String) {
        if (Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) return
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"תזכורות תזונה",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(context,reminder.ordinal,Intent(context,MainActivity::class.java).apply {
            flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=NotificationCompat.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_nutrition)
            .setAutoCancel(true).setContentTitle(reminder.label).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open).build()
        manager.notify(800+reminder.ordinal,notification)
    }
}

class ReminderWorker(context: Context, parameters: WorkerParameters): CoroutineWorker(context,parameters) {
    override suspend fun doWork(): Result {
        val reminder=Reminder.entries.firstOrNull { it.name==inputData.getString("type") } ?: return Result.failure()
        val setting=Reminders.get(applicationContext,reminder)
        if (!setting.enabled || setting.hour!=inputData.getInt("hour",-1) || setting.minute!=inputData.getInt("minute",-1)) {
            return Result.success()
        }
        val body=if (reminder in listOf(Reminder.Goals,Reminder.Summary)) nutrition(reminder) else reminder.body
        Reminders.notify(applicationContext,reminder,body)
        if (Reminders.get(applicationContext,reminder)==setting) {
            Reminders.schedule(applicationContext,reminder,setting,ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return Result.success()
    }
    private suspend fun nutrition(reminder: Reminder): String {
        val repository=(applicationContext as NutritionApplication).journal
        val snapshot=repository.dao.journal()?.let { json.decodeFromString<Snapshot>(it.data) } ?: return reminder.body
        val day=snapshot.days.lastOrNull { it.date==today().toString() } ?: return reminder.body
        return if(reminder==Reminder.Summary) {
            "בסנכרון האחרון: ${fmt(day.calories)} קק״ל · ${fmt(day.protein)} ג׳ חלבון · ${fmt(day.fat)} ג׳ שומן."
        } else {
            day.calorieGoal?.let { "בסנכרון האחרון: ${fmt(day.calories)} מתוך ${fmt(it.min)} קק״ל." } ?: reminder.body
        }
    }
}
