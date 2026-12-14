package com.osherdofek.nutritiondashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

@Composable
internal fun HistoryScreen(state: JournalState, today: LocalDate, modifier: Modifier) {
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    val selected = LocalDate.parse(date)
    val day = state.snapshot?.days?.lastOrNull { it.date==date }
    ScreenBody(modifier) {
        ScreenTitle("יומן יומי",selected.format(fullDate))
        Panel {
            DayButton(selected) { date=it.toString() }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                TextButton(onClick={date=selected.minusDays(1).toString()}) { Text("יום קודם") }
                TextButton(enabled=selected<today,onClick={date=selected.plusDays(1).toString()}) { Text("יום הבא") }
                TextButton(onClick={date=today.toString()}) { Text("היום") }
            }
        }
        if (day==null) {
            Panel { Caption("אין סיכום שמור לתאריך הזה.") }
        } else {
            Panel {
                SectionTitle("צריכה מול היעד")
                for ((label,value,goal) in listOf(Triple("קלוריות",day.calories,day.calorieGoal),
                    Triple("חלבון",day.protein,day.proteinGoal),Triple("שומן",day.fat,day.fatGoal))) {
                    val goalText=goal?.let { if (it.min==it.max) fmt(it.min) else fmt(it.min)+"–"+fmt(it.max) }
                    val percentage=goal?.let { fmt(100*value/it.min)+"%" }
                    Text("$label · ${fmt(value)}",style=MaterialTheme.typography.titleMedium)
                    Caption(if(goalText!=null) "יעד \u2066$goalText\u2069 · \u2066$percentage\u2069 מיעד המינימום" else "יעד לא מוגדר")
                }
            }
            Panel {
                SectionTitle("משקל ואימון")
                Text(day.weight?.let { "${fmt(it)} ק״ג" } ?: "לא נרשם משקל")
                Text(workoutTitle(day.workout))
                if (day.workoutNote.isNotBlank()) Caption(day.workoutNote)
            }
            SectionTitle("ארוחות")
            Meals(day.meals)
        }
    }
}

@Composable
internal fun WeightScreen(model: JournalViewModel, state: JournalState, today: LocalDate, modifier: Modifier) {
    var range by rememberSaveable { mutableIntStateOf(30) }
    var weight by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    val measurements = state.snapshot?.days.orEmpty().filter { it.weight!=null && it.date<=today.toString() }
    val visible = measurements.filter { range==0 || LocalDate.parse(it.date)>=today.minusDays(range.toLong()-1) }
    val busy by model.busy.collectAsStateWithLifecycle()
    fun average(days: Long): String = measurements.filter { LocalDate.parse(it.date)>=today.minusDays(days-1) }
        .mapNotNull(Day::weight).takeIf { it.isNotEmpty() }?.average()?.let(::fmt) ?: "—"
    ScreenBody(modifier) {
        ScreenTitle("מגמת משקל")
        Panel {
            Caption("מדידה אחרונה · ק״ג")
            Numeric(measurements.lastOrNull()?.weight?.let(::fmt) ?: "—",Green,MaterialTheme.typography.headlineLarge)
            val change = if(visible.size>=2) visible.last().weight!!-visible.first().weight!! else null
            if(change!=null) Caption("שינוי בטווח הנבחר · ${if(change>=0) "+" else "−"}${fmt(abs(change))} ק״ג")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) { Caption("ממוצע 7 ימים"); Numeric(average(7)) }
                Column(Modifier.weight(1f)) { Caption("ממוצע 30 ימים"); Numeric(average(30)) }
            }
        }
        Panel {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                listOf(7,30,90,0).forEach { days ->
                    FilterChip(range==days,{range=days},{Text(if(days==0) "הכול" else "$days ימים")})
                }
            }
            WeightChart(visible)
        }
        Panel {
            SectionTitle("רישום מדידה")
            DayButton(LocalDate.parse(date)) { date=it.toString() }
            DecimalField(weight,{weight=it},"משקל בק״ג")
            val kg=weight.number()?.takeIf { it in 20.0..350.0 }
            Button(enabled=kg!=null&&!busy,onClick={
                kg?.let { model.submit(entry("weight") { put("kg", it) },"${fmt(it)} ק״ג",LocalDate.parse(date)) }
                weight=""
            }) { Text("שמירת משקל") }
        }
        StatusText(state.notice)
        if (state.queue.isNotEmpty()) QueuePanel(model,state.queue)
        Panel {
            SectionTitle("מדידות בטווח")
            if (visible.isEmpty()) Caption("אין מדידות בטווח הנבחר.")
            var count by rememberSaveable(range) { mutableIntStateOf(15) }
            visible.takeLast(count).asReversed().forEachIndexed { index, day ->
                if(index>0) HorizontalDivider(color=Border)
                Row(Modifier.fillMaxWidth().padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.SpaceBetween) {
                    Caption(LocalDate.parse(day.date).format(shortDate))
                    Numeric(fmt(day.weight!!),style=MaterialTheme.typography.titleMedium)
                }
            }
            if (visible.size>count) TextButton(onClick={count+=30}) { Text("מדידות נוספות") }
        }
    }
}

@Composable
private fun WeightChart(days: List<Day>) {
    if (days.isEmpty()) {
        Caption("המדידות יופיעו כאן לאחר הסנכרון.")
        return
    }
    var selected by remember(days) { mutableIntStateOf(days.lastIndex) }
    val lower = days.minOf { it.weight!! }-0.2
    val upper = days.maxOf { it.weight!! }+0.2
    val first = LocalDate.parse(days.first().date)
    val span = ChronoUnit.DAYS.between(first,LocalDate.parse(days.last().date)).coerceAtLeast(1L)
    val positions = days.map { ChronoUnit.DAYS.between(first,LocalDate.parse(it.date)).toFloat()/span }
    fun x(fraction: Float,width: Float, inset: Float) =
        if(days.size==1) width/2 else inset+(1f-fraction)*(width-2*inset)
    Canvas(Modifier.fillMaxWidth().height(145.dp).semantics {
        contentDescription="גרף משקל. המדידות מופיעות גם ברשימה."
    }.pointerInput(days) {
        detectTapGestures { tap ->
            selected=positions.indices.minByOrNull { abs(x(positions[it],size.width.toFloat(),12.dp.toPx())-tap.x) }
                ?: days.lastIndex
        }
    }) {
        val margin=12.dp.toPx()
        repeat(4) { index ->
            val y=margin+index*(size.height-2*margin)/3
            drawLine(Border,Offset(0f,y),Offset(size.width,y))
        }
        val points=days.mapIndexed { index,day ->
            Offset(x(positions[index],size.width,margin),
                margin+(1.0-(day.weight!!-lower)/(upper-lower)).toFloat()*(size.height-2*margin))
        }
        points.zipWithNext().forEach { (a,b) -> drawLine(Green,a,b,2.dp.toPx()) }
        points.forEach { drawCircle(Green,2.5.dp.toPx(),it) }
        drawCircle(Surface,7.dp.toPx(),points[selected])
        drawCircle(Green,4.dp.toPx(),points[selected])
    }
    val point=days[selected]
    Caption("${LocalDate.parse(point.date).format(shortDate)} · ${fmt(point.weight!!)} ק״ג")
}
