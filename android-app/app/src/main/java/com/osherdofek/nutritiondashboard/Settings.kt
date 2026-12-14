package com.osherdofek.nutritiondashboard

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
internal fun SettingsScreen(model: JournalViewModel,state: JournalState,modifier: Modifier,back: () -> Unit) {
    val deployment by model.repo.deployment.collectAsStateWithLifecycle()
    var identifier by rememberSaveable(deployment) { mutableStateOf(deployment) }
    val busy by model.busy.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        model.finishConnection(it.data)
    }
    var confirm by remember { mutableStateOf(false) }
    ScreenBody(modifier) {
        ScreenTitle("הגדרות") { TextButton(onClick=back) { Text("חזרה") } }
        Panel {
            SectionTitle("חיבור ל־Google Sheets")
            Caption(if (state.connected) "החשבון אומת" else "התחבר עם החשבון שבבעלותו גיליון התזונה.")
            OutlinedTextField(identifier,{identifier=it.take(180)},Modifier.fillMaxWidth(),
                label={Text("מזהה פריסת Apps Script")},textStyle=TextStyle(textDirection=TextDirection.Ltr),singleLine=true,
                supportingText={Text("ב־Apps Script, העתק את מזהה פריסת API Executable מתפריט Deploy.")})
            Button(enabled=deploymentPattern.matches(identifier.trim())&&!busy,onClick={
                model.startConnection(identifier) { pending -> launcher.launch(IntentSenderRequest.Builder(pending).build()) }
            }) { Text("התחברות עם Google") }
            if (deployment.isNotBlank()) TextButton(enabled=!busy,onClick={confirm=true}) { Text("ניתוק ומחיקת נתונים מקומיים") }
            StatusText(state.notice)
        }
        ReminderSettings()
    }
    if (confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("לנתק את החשבון?")},
        text={Text("הפעולה תסיר מהמכשיר את עותק היומן, המועדפים והדיווחים שטרם סונכרנו.")},
        confirmButton={TextButton(onClick={confirm=false;model.disconnect()}) { Text("ניתוק") }},
        dismissButton={TextButton(onClick={confirm=false}) { Text("ביטול") }})
}

@Composable
private fun ReminderSettings() {
    val context=LocalContext.current
    var settings by remember { mutableStateOf(Reminder.entries.associateWith { Reminders.get(context,it) }) }
    var editing by remember { mutableStateOf<Reminder?>(null) }
    var awaiting by remember { mutableStateOf<Reminder?>(null) }
    var status by remember { mutableStateOf("") }
    fun set(key: Reminder,value: ReminderSetting) {
        Reminders.set(context,key,value)
        settings=settings+(key to value)
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val key=awaiting
        awaiting=null
        if (key!=null && granted) set(key,settings.getValue(key).copy(enabled=true))
        else status="אפשר להפעיל התראות גם בהגדרות Android."
    }
    Panel {
        SectionTitle("תזכורות")
        Caption("זמני התזכורת לפי שעון המכשיר. Android עשויה לדחות תזכורת כשהמכשיר במצב חיסכון.")
        Reminder.entries.forEachIndexed { index,key ->
            if(index>0) HorizontalDivider(color=Border)
            val value=settings.getValue(key)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(key.label,style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={editing=key}) {
                        Text(String.format(Locale.US,"%02d:%02d",value.hour,value.minute))
                    }
                }
                Switch(value.enabled,onCheckedChange={enabled ->
                    status=""
                    if (enabled && !Reminders.permitted(context)) {
                        if (Build.VERSION.SDK_INT>=33) {
                            awaiting=key
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else status="אפשר לאשר התראות בהגדרות Android."
                    } else set(key,value.copy(enabled=enabled))
                })
            }
        }
        StatusText(status)
    }
    editing?.let { key ->
        val value=settings.getValue(key)
        var hour by remember(key) { mutableStateOf(String.format(Locale.US,"%02d",value.hour)) }
        var minute by remember(key) { mutableStateOf(String.format(Locale.US,"%02d",value.minute)) }
        val hourNumber=hour.toIntOrNull()?.takeIf { it in 0..23 }
        val minuteNumber=minute.toIntOrNull()?.takeIf { it in 0..59 }
        AlertDialog(onDismissRequest={editing=null},title={Text(key.label)},text={
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                ReminderTimeField(hour,{hour=it},"שעה",Modifier.weight(1f))
                ReminderTimeField(minute,{minute=it},"דקות",Modifier.weight(1f))
            }
        },confirmButton={
            TextButton(enabled=hourNumber!=null&&minuteNumber!=null,onClick={
                if(hourNumber!=null&&minuteNumber!=null) {
                    set(key,value.copy(hour=hourNumber,minute=minuteNumber))
                    editing=null
                }
            }) { Text("שמירה") }
        },
            dismissButton={TextButton(onClick={editing=null}) { Text("ביטול") }})
    }
}

@Composable
private fun ReminderTimeField(value: String, change: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(value,{change(it.filter(Char::isDigit).take(2))},modifier,
        label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        textStyle=TextStyle(textDirection=TextDirection.Ltr),singleLine=true)
}
