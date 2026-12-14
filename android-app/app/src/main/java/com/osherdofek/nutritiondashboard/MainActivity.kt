package com.osherdofek.nutritiondashboard

import android.os.Bundle
import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val Ink = Color(0xFF111613)
internal val Surface = Color(0xFF1A231E)
internal val Lift = Color(0xFF24332A)
internal val Border = Color(0xFF35443A)
internal val White = Color(0xFFF0F5EE)
internal val Muted = Color(0xFFACBDB0)
internal val Green = Color(0xFFB0ED9D)
internal val Yellow = Color(0xFFF1D17D)
internal val Blue = Color(0xFF9DC9FE)
internal val Coral = Color(0xFFFFB9AC)
internal val hebrew = Locale.forLanguageTag("he-IL")
internal val fullDate = DateTimeFormatter.ofPattern("EEEE, d בMMMM", hebrew)
internal val shortDate = DateTimeFormatter.ofPattern("d.M.yyyy")

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        val configuration = Configuration(base.resources.configuration).apply { setLocale(hebrew) }
        super.attachBaseContext(base.createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { NutritionTheme { NutritionApp(viewModel()) } }
    }
}

@Composable
internal fun NutritionTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = darkColorScheme(primary=Green,onPrimary=Ink,primaryContainer=Lift,onPrimaryContainer=White,
                secondary=Blue,secondaryContainer=Lift,onSecondaryContainer=Green,background=Ink,onBackground=White,
                surface=Surface,onSurface=White,surfaceVariant=Lift,onSurfaceVariant=Muted,outline=Border,
                outlineVariant=Border,error=Coral),
            typography = Typography(
                headlineLarge=TextStyle(fontSize=35.sp,fontWeight=FontWeight.Bold,lineHeight=42.sp),
                headlineMedium=TextStyle(fontSize=26.sp,fontWeight=FontWeight.Bold,lineHeight=34.sp),
                titleLarge=TextStyle(fontSize=21.sp,fontWeight=FontWeight.SemiBold,lineHeight=29.sp)
            ),
            content=content
        )
    }
}

private enum class Tab(val title: String, val icon: ImageVector) {
    Today("היום",Icons.Default.Home),
    Add("דיווח",Icons.Default.AddCircle),
    Library("מזון",Icons.Default.Favorite),
    Weight("משקל",Icons.Default.Info),
    History("יומן",Icons.Default.DateRange)
}

@Composable
private fun NutritionApp(model: JournalViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf(Tab.Today.name) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var dayKey by rememberSaveable { mutableStateOf(today().toString()) }
    val current = LocalDate.parse(dayKey)
    BackHandler(enabled=settings||route!=Tab.Today.name) {
        if (settings) settings=false else route=Tab.Today.name
    }
    LaunchedEffect(Unit) {
        model.refresh()
        while (true) {
            dayKey = today().toString()
            delay(30_000)
        }
    }
    Scaffold(
        containerColor=Ink,
        contentWindowInsets=WindowInsets.statusBars,
        bottomBar={
            if (!settings) NavigationBar(containerColor=Surface) {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(selected=route==tab.name,onClick={route=tab.name},
                        icon={Icon(tab.icon,contentDescription=null)},label={Text(tab.title)},
                        colors=NavigationBarItemDefaults.colors(indicatorColor=Lift,selectedIconColor=Green,
                            selectedTextColor=Green,unselectedTextColor=Muted,unselectedIconColor=Muted))
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),contentAlignment=Alignment.TopCenter) {
            val width = Modifier.widthIn(max=720.dp).fillMaxWidth()
            when {
                settings -> SettingsScreen(model,state,width) { settings=false }
                route==Tab.Add.name -> AddScreen(model,state,width)
                route==Tab.Library.name -> LibraryScreen(model,state,width)
                route==Tab.Weight.name -> WeightScreen(model,state,current,width)
                route==Tab.History.name -> HistoryScreen(state,current,width)
                else -> Dashboard(model,state,current,width,{settings=true},{route=Tab.Add.name})
            }
        }
    }
}

@Composable
internal fun ScreenBody(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    LazyColumn(modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=12.dp,bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(15.dp),content=content)
        }
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier.fillMaxWidth(), content: @Composable ColumnScope.() -> Unit) {
    Card(modifier=modifier.border(1.dp,Border,RoundedCornerShape(22.dp)),shape=RoundedCornerShape(22.dp),
        colors=CardDefaults.cardColors(containerColor=Surface,contentColor=White)) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
}

@Composable
internal fun ScreenTitle(title: String, subtitle: String? = null, actions: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            if (subtitle != null) Text(subtitle,color=Muted,style=MaterialTheme.typography.bodyMedium)
            Text(title,Modifier.semantics { heading() },style=MaterialTheme.typography.headlineLarge,color=White)
        }
        actions?.invoke()
    }
}

@Composable
internal fun SectionTitle(title: String) {
    Text(title,Modifier.semantics { heading() },style=MaterialTheme.typography.titleLarge,color=White)
}

@Composable
internal fun Caption(text: String) = Text(text,color=Muted,style=MaterialTheme.typography.bodyMedium)

internal fun fmt(value: Double): String = NumberFormat.getNumberInstance(Locale.US).apply {
    maximumFractionDigits=1
    isGroupingUsed=true
}.format(value)

@Composable
internal fun Numeric(value: String, color: Color = White, style: TextStyle = MaterialTheme.typography.headlineMedium) {
    Text(value,color=color,style=style.copy(textDirection=TextDirection.Ltr),maxLines=1)
}

@Composable
internal fun StatusText(message: String) {
    if (message.isNotBlank()) Text(message,color=Muted,style=MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Dashboard(
    model: JournalViewModel, state: JournalState, current: LocalDate, modifier: Modifier,
    openSettings: () -> Unit, add: () -> Unit
) {
    val days = state.snapshot?.days.orEmpty()
    val day = days.lastOrNull { it.date==current.toString() }
    val latest = days.lastOrNull { it.weight!=null && it.date<=current.toString() }
    ScreenBody(modifier) {
        ScreenTitle("יומן תזונה",current.format(fullDate)) {
            IconButton(onClick=model::refresh) { Icon(Icons.Default.Refresh,"סנכרון",tint=Muted) }
            IconButton(onClick=openSettings) { Icon(Icons.Default.Settings,"הגדרות",tint=Green) }
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (state.connected) Green else Yellow))
            val sync = state.snapshot?.let { Instant.parse(it.syncedAt).atZone(journalZone).format(DateTimeFormatter.ofPattern("d.M · HH:mm")) }
            Caption(when {
                sync!=null -> "סנכרון אחרון  •  $sync"
                state.connected -> "ממתין לסנכרון ראשון"
                else -> "ממתין לחיבור ל־Google Sheets"
            })
        }
        if (state.snapshot == null) {
            Panel {
                Caption("חיבור לחשבון Google יציג כאן את הארוחות, המשקל והיעדים מהגיליון.")
                FilledTonalButton(onClick=openSettings) { Text("חיבור לגיליון") }
            }
        } else if (day == null) {
            Caption("טרם התקבל סיכום להיום. אפשר לנסות לסנכרן את הגיליון.")
        }
        if (day != null) {
            Metric("קלוריות",day.calories,day.calorieGoal,"קק״ל",Yellow,hero=true)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Metric("חלבון",day.protein,day.proteinGoal,"גרם",Green,Modifier.weight(1f))
                Metric("שומן",day.fat,day.fatGoal,"גרם",Blue,Modifier.weight(1f))
            }
        }
        if (state.snapshot != null) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Panel(Modifier.weight(1f)) {
                    Caption("משקל אחרון")
                    Numeric(latest?.weight?.let(::fmt) ?: "—")
                    Caption(latest?.let { LocalDate.parse(it.date).format(shortDate)+" · ק״ג" } ?: "טרם נרשם")
                }
                Panel(Modifier.weight(1f)) {
                    Caption("אימון היום")
                    Text(workoutTitle(day?.workout),style=MaterialTheme.typography.titleLarge)
                    if (!day?.workoutNote.isNullOrBlank()) Caption(day!!.workoutNote)
                }
            }
        }
        if (state.queue.isNotEmpty()) QueuePanel(model,state.queue)
        StatusText(state.notice)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle("ארוחות היום") }
            TextButton(onClick=add) { Text("הוספת דיווח") }
        }
        Meals(day?.meals.orEmpty())
    }
}

internal fun workoutTitle(minutes: Int?): String = when (minutes) {
    null -> "טרם נרשם"
    0 -> "מנוחה"
    else -> "$minutes דקות"
}

@Composable
internal fun Metric(
    name: String, value: Double, goal: Goal?, unit: String, color: Color,
    modifier: Modifier = Modifier.fillMaxWidth(), hero: Boolean = false
) {
    Panel(modifier) {
        Text(name,color=color,style=MaterialTheme.typography.titleMedium)
        Numeric(fmt(value),color,if (hero) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium)
        if (goal == null) {
            Caption("יעד לא מוגדר")
        } else {
            val range = if (goal.min==goal.max) fmt(goal.min) else "${fmt(goal.min)}–${fmt(goal.max)}"
            val fraction = (value/goal.min).toFloat()
            val progress by animateFloatAsState(fraction.coerceIn(0f,1f),tween(620),label=name)
            Caption("יעד  \u2066$range\u2069 $unit")
            LinearProgressIndicator(progress={progress}, modifier=Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                color=color,trackColor=Lift, gapSize=0.dp,drawStopIndicator={})
            Caption(when {
                value<goal.min -> "נותרו ${fmt(goal.min-value)} $unit"
                value<=goal.max -> "היעד הושג"
                else -> "${fmt(value-goal.max)} $unit מעל היעד"
            })
        }
    }
}

@Composable
internal fun Meals(meals: List<Meal>) {
    if (meals.isEmpty()) {
        Panel { Caption("אין ארוחות שמורות ליום הזה.") }
        return
    }
    Panel {
        meals.forEachIndexed { index, meal ->
            if (index>0) HorizontalDivider(color=Border,modifier=Modifier.padding(vertical=3.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(meal.name,style=MaterialTheme.typography.titleMedium)
                    Caption("${meal.quantity} · ${fmt(meal.protein)} ג׳ חלבון · ${fmt(meal.fat)} ג׳ שומן")
                    if (meal.note.isNotBlank()) Caption(meal.note)
                }
                Numeric(fmt(meal.calories),Yellow,MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
internal fun QueuePanel(model: JournalViewModel, reports: List<QueuedReport>) {
    Panel {
        SectionTitle("דיווחים בתור (${reports.size})")
        reports.forEach { report ->
            Text(report.caption,style=MaterialTheme.typography.titleSmall)
            Caption(report.error ?: "ממתין לסנכרון")
            Row {
                if (report.retryable) TextButton(onClick={model.retry(report.id)}) { Text("ניסיון חוזר") }
                TextButton(onClick={model.discard(report.id)}) { Text("הסרה מהתור") }
            }
        }
    }
}
