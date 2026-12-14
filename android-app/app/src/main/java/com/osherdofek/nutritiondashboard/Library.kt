package com.osherdofek.nutritiondashboard

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun LibraryScreen(model: JournalViewModel, state: JournalState, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<LibraryFood?>(null) }
    val busy by model.busy.collectAsStateWithLifecycle()
    val lists = remember(state.snapshot) {
        val recent = state.snapshot?.days.orEmpty().asReversed().flatMap { it.meals.asReversed() }.map(Meal::asSaved)
        val groups = recent.groupBy { it.name.lowercase().trim() }
        recent.distinctBy { it.name.lowercase().trim()+"|"+it.quantity } to
            groups.values.filter { it.size>1 }.sortedByDescending { it.size }.map { it.first() }
    }
    val curated = state.snapshot?.library.orEmpty()
    val products: List<Pair<SavedFood?, LibraryFood>> = when (filter) {
        1 -> state.foods.filter { it.first.favorite }
        2 -> state.foods.filter { it.first.recipe } + curated.filter { it.grams == null }.map { null to it }
        3 -> (curated.filter { it.grams != null }+lists.second).map { null to it }
        else -> lists.first.map { null to it }
    }
    val matches=products.filter { (_,food)-> query.isBlank()||food.name.contains(query.trim(),ignoreCase=true) }
    ScreenBody(modifier) {
        ScreenTitle("ספריית מזון")
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("חיפוש לפי שם")},singleLine=true)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            listOf("אחרונים","מועדפים","מתכונים","נפוצים").forEachIndexed { index,name ->
                FilterChip(filter==index,{filter=index},{Text(name)})
            }
        }
        StatusText(state.notice)
        if (matches.isEmpty()) Panel { Caption("לא נמצאו פריטים.") }
        var limit by rememberSaveable(filter,query) { mutableIntStateOf(20) }
        matches.take(limit).forEach { (saved,food) ->
            Panel {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(food.name,style=MaterialTheme.typography.titleMedium)
                        Caption("${food.quantity} · ${fmt(food.calories)} קק״ל")
                    }
                    TextButton(enabled=!busy,onClick={selected=food}) { Text("כמות") }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    val portion=food.food(1.0,food.quantity)
                    TextButton(enabled=portion.valid()&&!busy,onClick={
                        model.submit(foodsEntry(listOf(portion)),food.name)
                    }) { Text("הוספה מהירה") }
                    if (saved==null) TextButton(enabled=!busy,onClick={model.saveFavorite(food,false)}) { Text("למועדפים") }
                    else TextButton(enabled=!busy,onClick={model.removeFavorite(saved.id)}) { Text("הסרה") }
                }
            }
        }
        if(matches.size>limit) TextButton(onClick={limit+=20}) { Text("פריטים נוספים") }
    }
    selected?.let { food ->
        Dialog(onDismissRequest={selected=null}) {
            Column(Modifier.heightIn(max=540.dp).verticalScroll(rememberScrollState())) {
                FoodEditor(product=food,busy=busy,onSave={
                    model.submit(foodsEntry(listOf(it)),it.name); selected=null
                },onRecipe={model.saveFavorite(it,false)})
            }
        }
    }
}
