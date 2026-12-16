package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The app's usual choice sheet: radio cards, Done. */
@Composable
internal fun ChoiceSheet(title: String, options: List<Pair<String, String?>>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    MeruSheet(onDismissRequest = onDismiss) {
        SheetScaffold(title = title, onClose = onDismiss, primaryLabel = "Done", onPrimary = onDismiss) {
            Column(Modifier.padding(horizontal = 16.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                options.forEachIndexed { i, (name, line) ->
                    RadioCard(selected = i == selected, onClick = { onPick(i) }, title = name, subtitle = line)
                }
            }
        }
    }
}
