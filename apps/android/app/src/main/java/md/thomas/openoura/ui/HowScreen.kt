package md.thomas.openoura.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.How

/** Opens the page about a number, from wherever the number is shown. */
internal val LocalHow = staticCompositionLocalOf<(How) -> Unit> { {} }

/** Beside every number and chart that is worked out: the way to how. */
@Composable
internal fun HowLink(how: How, says: String = "How this is worked out") {
    val open = LocalHow.current
    val colors = Obs.colors
    Row(
        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { open(how) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(says, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.link)
        Text("›", Modifier.clearAndSetSemantics { }, fontFamily = Obs.prose, fontSize = 18.sp, color = colors.ink2)
    }
}

/** One number explained, or with none chosen the list of them all. */
@Composable
fun HowScreen(how: How?, onOpen: (How) -> Unit, onOpenAll: () -> Unit) {
    Sheet(how?.title ?: "How it is worked out") {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (how == null) {
                Said("Where each number in the app comes from, how it is made, and what it cannot tell you.")
                for (h in How.entries) ActionRow(h.title, go = true) { onOpen(h) }
                Rule("how sure is it")
                for (m in How.Made.entries - How.Made.YOURS) Said("${m.label}: ${m.about.replaceFirstChar { it.lowercase() }}")
                Said("Nearly all of the app is written by an AI. It is not a medical device, and nothing here is medical advice.")
                return@Column
            }
            Said(how.what, strong = true)
            Said("${how.made.label}. ${how.made.about}")
            Rule("how")
            for (step in how.steps) Point(step)
            Rule("what it cannot tell you")
            for (limit in how.limits) Point(limit)
            if (how.sources.isNotEmpty()) {
                Rule("from")
                for (source in how.sources) Said(source)
            }
            ActionRow("All the numbers", go = true, onClick = onOpenAll)
        }
    }
}

@Composable
private fun Point(text: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("·", Modifier.clearAndSetSemantics { }, fontFamily = Obs.mono, fontSize = 14.sp, lineHeight = 19.sp, color = Obs.colors.ink2)
    Said(text)
}
