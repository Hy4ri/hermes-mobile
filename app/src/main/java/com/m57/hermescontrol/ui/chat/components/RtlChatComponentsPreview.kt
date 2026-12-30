package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ClarifyUi
import com.m57.hermescontrol.ui.chat.MarkdownText
import com.m57.hermescontrol.ui.chat.TodoItem

/** Static RTL fixtures for mixed Arabic/English chat surfaces; no gateway connection. */
@Preview(name = "RTL code and diff", widthDp = 360, locale = "ar")
@Composable
private fun RtlCodeAndDiffPreview() {
    RtlPreviewColumn {
        CodeBlockCard(
            code = "fun greet(name: String) {\n    println(\"Hello, \$name\")\n}",
            language = "kotlin",
            onCopy = {},
        )
        DiffViewCard(
            diffText =
                "--- a/greet.kt\n" +
                    "+++ b/greet.kt\n" +
                    "@@ -1,3 +1,3 @@\n" +
                    " fun greet(name: String) {\n" +
                    "-    println(\"Hello, \$name\")\n" +
                    "+    println(\"مرحبا, \$name\")\n" +
                    " }",
            filePath = "app/greet.kt",
        )
    }
}

@Preview(name = "RTL progress and search", widthDp = 360, locale = "ar")
@Composable
private fun RtlProgressAndSearchPreview() {
    RtlPreviewColumn {
        TaskProgressChip(
            visible = true,
            running = true,
            todos = listOf(TodoItem(id = "1", content = "مراجعة ملفات RTL", status = "in_progress")),
            indicators = emptyList(),
            processes = emptyList(),
            onClick = {},
        )
        // Idle: the plan is still open but nothing runs, so a static plan icon replaces the spinner.
        TaskProgressChip(
            visible = true,
            running = false,
            todos = listOf(TodoItem(id = "1", content = "مراجعة ملفات RTL", status = "in_progress")),
            indicators = emptyList(),
            processes = emptyList(),
            onClick = {},
        )
        SearchBarRow(
            searchQuery = "RTL",
            onQueryChange = {},
            searchMatchCount = 12,
            currentMatchIndex = 2,
            onNavigateUp = {},
            onNavigateDown = {},
            onClose = {},
        )
    }
}

@Preview(name = "RTL clarify and reasoning", widthDp = 360, locale = "ar")
@Composable
private fun RtlClarifyAndReasoningPreview() {
    RtlPreviewColumn {
        ClarifyBubble(
            clarifyRequest =
                ClarifyUi(
                    text = "هل تريد المتابعة مع الخطة الحالية؟",
                    options = listOf("نعم", "لا", "Review first"),
                ),
            onRespondSingle = {},
            onRespondBatch = {},
            onDismiss = {},
        )
        ReasoningCard(
            reasoningText = "أولاً أقرأ الملفات، then I compare the RTL layout.",
            isStreaming = true,
        )
    }
}

@Preview(name = "RTL markdown table", widthDp = 360, locale = "ar")
@Composable
private fun RtlMarkdownTablePreview() {
    RtlPreviewColumn {
        MarkdownText(
            text =
                "| الاسم Name | الوصف |\n" +
                    "| --- | --- |\n" +
                    "| قيمة | A considerably longer English value |",
            textColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RtlPreviewColumn(content: @Composable () -> Unit) {
    // Layoutlib localizes resources but does not propagate RTL to the root.
    val direction =
        if (LocalConfiguration.current.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        HermesControlTheme {
            Surface {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    content()
                }
            }
        }
    }
}
