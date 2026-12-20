package ru.redpillcloud.redshift.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import ru.redpillcloud.redshift.service.*
import ru.redpillcloud.redshift.ui.theme.VpnColors

/** The same action for the Home shortcut and Servers row. */
@Composable
internal fun rememberAutoAction(): () -> Unit {
    val servers = RedShiftState.servers.toList()
    val options = remember(servers) { autoSources(servers) }
    var choosing by remember { mutableStateOf(false) }
    val apply: (String) -> Unit = { choice ->
        choosing = false
        if (scopedAutoOrder(choice, RedShiftState.servers.toList()).isNotEmpty()) {
            RedShiftState.selectServer(choice)
            RedShiftState.restartConnection()
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(t("auto_source")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(t("auto_source_help"))
                options.forEachIndexed { index, option ->
                    val label = option.host ?: t("auto_key")
                    val selected = if (option.choice == RedShiftState.selectedServerId) "✓ " else ""
                    TextButton(onClick = { apply(option.choice) }, modifier = Modifier.fillMaxWidth()) {
                        Text("$selected№${index + 1} · $label (${option.count})", color = VpnColors.TextPrimary)
                    }
                }
                TextButton(onClick = { apply(AUTO_SERVER_ID) }) {
                    Text(t("auto_all"), color = VpnColors.TextSecondary)
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(t("cancel")) } },
        containerColor = VpnColors.Background,
        titleContentColor = VpnColors.TextPrimary,
        textContentColor = VpnColors.TextSecondary
    )
    return {
        if (options.size == 1) apply(options.first().choice)
        else if (options.isNotEmpty()) choosing = true
    }
}
