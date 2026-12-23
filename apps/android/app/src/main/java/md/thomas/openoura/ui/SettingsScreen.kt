package md.thomas.openoura.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.thomas.openoura.backup.Backup
import md.thomas.openoura.backup.Sealed
import md.thomas.openoura.ble.Companion
import md.thomas.openoura.notify.Reminder
import md.thomas.openoura.notify.Reminders

/** Everything that is set once: the profile, the backup, syncing by itself, and what to be told. */
@Composable
fun SettingsScreen(onOpenProfile: () -> Unit, onRestored: () -> Unit, onBack: () -> Unit) {
    Sheet("Settings", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Rule("you")
            ActionRow("Profile: age, height, weight", onOpenProfile)
            BackupPart(onRestored)
            CompanionPart()
            ReminderPart()
        }
    }
}

private enum class Ask { NOTHING, NEW_PASSWORD, OPEN_PASSWORD }

@Composable
private fun BackupPart(onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(Backup.state(context)) }
    var ask by remember { mutableStateOf(Ask.NOTHING) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var sure by remember { mutableStateOf(false) }

    fun work(saying: String, what: suspend () -> String?) {
        working = saying
        note = null
        scope.launch {
            note = try {
                withContext(Dispatchers.IO) { what() }
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
            state = Backup.state(context)
            working = null
        }
    }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backup.MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val chosen = password
        password = ""; again = ""; ask = Ask.NOTHING
        work("backing up…") {
            Backup.turnOn(context, uri, chosen)
            Backup.writeNow(context)?.let { "It could not be saved there: $it" }
                ?: "Saved. From now on it is saved again by itself, about once a day."
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val chosen = password
        password = ""; ask = Ask.NOTHING
        work("restoring…") {
            val about = Backup.restore(context, uri, chosen)
            withContext(Dispatchers.Main) { onRestored() }
            "Restored the backup from ${fmtMoment(about.createdAtUnix)}. If the ring will not connect to " +
                "this phone, factory-reset it and pair it again: it gets the same key and keeps its history."
        }
    }

    Rule("backup")
    Said(
        "Your nights exist only on this phone. A backup puts all of it in one file, locked with a " +
            "password, in Google Drive or anywhere else you keep files."
    )
    working?.let { Said(it) }
    note?.let { Said(it, strong = true) }

    if (working == null) when (ask) {
        Ask.NOTHING -> {
            if (state.on) {
                ObsStat("file", state.fileName ?: "")
                ObsStat("last saved", state.doneAtMs?.let { fmtMoment(it / 1000) } ?: "not yet")
                state.problem?.let { Said("Last time it failed: $it", strong = true) }
                ActionRow("Back up now") {
                    work("backing up…") { Backup.writeNow(context)?.let { "It could not be saved: $it" } ?: "Saved." }
                }
                ActionRow(if (sure) "Tap again to stop backing up" else "Stop backing up") {
                    if (sure) { Backup.turnOff(context); state = Backup.state(context) }
                    sure = !sure
                }
            } else {
                ActionRow("Turn on backup") { ask = Ask.NEW_PASSWORD; note = null }
            }
            ActionRow("Restore from a backup") { ask = Ask.OPEN_PASSWORD; note = null }
        }
        Ask.NEW_PASSWORD -> {
            Said(
                "Choose a password and write it down. Without it nobody can open the backup, you included.",
                strong = true,
            )
            Secret("password, at least ${Sealed.MIN_PASSWORD} characters", password) { password = it }
            Secret("the same again", again) { again = it }
            val ready = password.length >= Sealed.MIN_PASSWORD && password == again
            if (again.isNotEmpty() && password != again) Said("The two are not the same yet.")
            if (ready) ActionRow("Choose where to keep it") { create.launch(Backup.FILE_NAME) }
            ActionRow("Cancel") { ask = Ask.NOTHING; password = ""; again = "" }
        }
        Ask.OPEN_PASSWORD -> {
            Said("This replaces what the app holds now with what is in the backup.", strong = true)
            Secret("the backup's password", password) { password = it }
            if (password.isNotEmpty()) ActionRow("Choose the backup file") { open.launch(arrayOf("*/*")) }
            ActionRow("Cancel") { ask = Ask.NOTHING; password = "" }
        }
    }
}

@Composable
private fun CompanionPart() {
    val context = LocalContext.current
    if (!Companion.offered(context)) return
    var on by remember { mutableStateOf(Companion.on(context)) }
    var note by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        on = Companion.on(context)
    }
    Rule("sync in the background")
    Said(
        if (on) "On. Android lets the app finish a sync in the background, app open or not."
        else "The app syncs when it hears the ring, and every few hours. Android may cut a long one " +
            "short, unless it knows that the ring belongs to this app. Pair the ring first, and have " +
            "it on its charger."
    )
    note?.let { Said(it, strong = true) }
    if (on) {
        ActionRow("Turn off") { Companion.turnOff(context); on = false }
    } else {
        ActionRow("Turn on") {
            note = "looking for the ring…"
            Companion.request(
                context,
                ask = { note = null; launcher.launch(IntentSenderRequest.Builder(it).build()) },
                done = { problem -> on = Companion.on(context); note = problem?.let { "It did not work: $it" } },
            )
        }
    }
}

@Composable
private fun ReminderPart() {
    val context = LocalContext.current
    Rule("tell me")
    for (reminder in Reminder.entries) {
        var on by remember { mutableStateOf(Reminders.isOn(context, reminder)) }
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Switch, onClickLabel = if (on) "turn off" else "turn on") {
                    on = !on
                    Reminders.set(context, reminder, on)
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(reminder.title, fontFamily = Obs.mono, fontSize = 13.sp, color = Obs.colors.ink)
                Said(reminder.about)
            }
            Text(
                if (on) "on" else "off",
                fontFamily = Obs.mono, fontSize = 13.sp, color = if (on) Obs.colors.good else Obs.colors.muted,
            )
        }
    }
    ActionRow("Android's notification settings") {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        )
    }
}

@Composable
internal fun Said(text: String, strong: Boolean = false) = Text(
    text,
    Modifier.fillMaxWidth(),
    fontFamily = Obs.prose,
    fontSize = 13.sp,
    color = if (strong) Obs.colors.ink else Obs.colors.muted,
)

@Composable
private fun Secret(label: String, value: String, onChange: (String) -> Unit) {
    val colors = Obs.colors
    var shown by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
            Text(
                if (shown) "hide" else "show",
                Modifier.clickable { shown = !shown }.padding(8.dp),
                fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            textStyle = TextStyle(fontFamily = Obs.mono, fontSize = 16.sp, color = colors.ink),
            cursorBrush = SolidColor(colors.ink),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
                .background(colors.rule.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 14.dp),
        )
    }
}
