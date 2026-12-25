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

@Composable
private fun BackupPart(onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(Backup.state(context)) }
    var note by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var lock by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var sure by remember { mutableStateOf(false) }
    // The file picked to restore from, and whether it has a password.
    var found by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }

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

    fun place(uri: Uri?) {
        if (uri == null) return
        val chosen = password.takeIf { lock }
        password = ""; again = ""; lock = false
        work("saving…") {
            Backup.turnOn(context, uri, chosen)
            Backup.writeNow(context)?.let { "It could not be saved there: $it" }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backup.MIME), ::place)
    val createLocked = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backup.LOCKED_MIME), ::place)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) work("looking at the file…") { found = uri to Backup.isLocked(context, uri); null }
    }

    Rule("backup")
    val waiting = working
    val chosen = found
    if (waiting != null) {
        Said(waiting, strong = true)
        return
    }
    note?.let { Said(it, strong = true) }

    if (chosen != null) {
        val (uri, locked) = chosen
        Said("This replaces what the app holds now with what is in the backup.", strong = true)
        if (locked) {
            Said("This backup is locked. Type the password you chose when you made it.")
            Secret("the backup's password", password) { password = it }
        }
        if (!locked || password.isNotEmpty()) ActionRow("Restore this backup") {
            val secret = password.takeIf { locked }
            password = ""; found = null
            work("restoring…") {
                val about = Backup.restore(context, uri, secret)
                withContext(Dispatchers.Main) { onRestored() }
                "Restored the backup from ${fmtMoment(about.createdAtUnix)}. If the ring will not connect to " +
                    "this phone, factory-reset it and pair it again: it gets the same key and keeps its history."
            }
        }
        ActionRow("Cancel") { found = null; password = "" }
        return
    }

    if (state.on) {
        val done = state.doneAtMs
        Text(
            when {
                done == null -> "Not saved yet"
                state.place == Backup.Place.DRIVE -> "Saved in Google Drive"
                state.place == Backup.Place.THIS_PHONE -> "Saved on this phone only"
                else -> "Backup is on"
            },
            fontFamily = Obs.serif, fontSize = 20.sp,
            color = if (done != null && state.problem == null && state.place != Backup.Place.THIS_PHONE) Obs.colors.good else Obs.colors.ink,
        )
        if (state.place == Backup.Place.THIS_PHONE) {
            Said("If the phone is lost, so is the backup. Stop it here and start again with Drive.", strong = true)
        }
        ObsStat("file", state.fileName ?: "")
        ObsStat("last saved", done?.let { fmtMoment(it / 1000) } ?: "not yet")
        ObsStat("password", if (state.locked) "yes" else "none")
        state.problem?.let { Said("Last time it failed: $it", strong = true) }
        Said("Saved again by itself after a sync, about once a day.")
        ActionRow("Back up now") {
            work("saving…") { Backup.writeNow(context)?.let { "It could not be saved: $it" } }
        }
        if (state.locked) ActionRow("Save it without a password from now on") {
            work("saving…") { Backup.unlock(context); Backup.writeNow(context)?.let { "It could not be saved: $it" } }
        }
        ActionRow(if (sure) "Tap again to stop backing up" else "Stop backing up") {
            if (sure) { Backup.turnOff(context); state = Backup.state(context) }
            sure = !sure
        }
    } else {
        Said(
            "Your nights exist only on this phone. Keep a copy in your Google Drive, and the app saves it " +
                "again by itself about once a day."
        )
        Said(
            "Android opens its file picker. Tap the menu at the top left, choose Drive, pick a folder, and tap Save.",
            strong = true,
        )
        val ready = !lock || (password.length >= Sealed.MIN_PASSWORD && password == again)
        if (lock) {
            Said("Write the password down. Without it nobody can open the backup, you included.", strong = true)
            Secret("password, at least ${Sealed.MIN_PASSWORD} characters", password) { password = it }
            Secret("the same password again", again) { again = it }
            if (again.isNotEmpty() && password != again) Said("The two are not the same yet.", strong = true)
        }
        if (ready) BigButton("Save to Google Drive", enabled = true) {
            if (lock) createLocked.launch(Backup.LOCKED_NAME) else create.launch(Backup.FILE_NAME)
        }
        ActionRow(if (lock) "No password after all" else "Lock it with a password too (optional)") {
            lock = !lock; password = ""; again = ""
        }
        if (!lock) Said("Without a password, anyone who can get into your Drive can read the file: your nights and the ring's key.")
    }
    ActionRow("Restore from a backup") { note = null; open.launch(arrayOf("*/*")) }
}

@Composable
internal fun CompanionPart() {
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
