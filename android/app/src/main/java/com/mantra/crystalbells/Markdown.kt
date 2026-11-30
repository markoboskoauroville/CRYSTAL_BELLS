package com.mantra.crystalbells

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Enough Markdown for the About texts: # and ## headings, - bullets, paragraphs; ** marks are dropped. */
@Composable
fun Markdown(src: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        val paras = src.replace("**", "").split(Regex("\n\\s*\n"))
        for (p in paras) {
            val t = p.trim()
            if (t.isEmpty()) continue
            when {
                t.startsWith("## ") -> BasicText(t.removePrefix("## ").lowercase(), Modifier.padding(top = 18.dp, bottom = 6.dp), style = mono(16, GOLD, true))
                t.startsWith("# ") -> BasicText(t.removePrefix("# ").lowercase(), Modifier.padding(top = 8.dp, bottom = 8.dp), style = mono(19, SAND, true))
                t.startsWith("- ") -> t.lines().forEach { l ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        BasicText("·  ", style = mono(14, GOLD, true))
                        BasicText(l.trim().removePrefix("- "), style = mono(14, SAND))
                    }
                }
                t.startsWith("\"") -> BasicText(t.replace("\n", " "), Modifier.padding(vertical = 6.dp, horizontal = 10.dp), style = mono(14, Color_quote))
                else -> BasicText(t.replace("\n", " "), Modifier.padding(vertical = 6.dp), style = mono(14, SAND))
            }
        }
    }
}

private val Color_quote = androidx.compose.ui.graphics.Color(0xFFD9CBA8)
