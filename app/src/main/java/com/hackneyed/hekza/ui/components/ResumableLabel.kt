package com.hackneyed.hekza.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val ResumableYes = Color(0xFF4CAF50)
private val ResumableNo = Color(0xFFEF5350)

/** Green "Resumable: Yes" or red "Resumable: No" for the confirmation sheet. */
fun resumableLabel(supportsRanges: Boolean): AnnotatedString = buildAnnotatedString {
    withStyle(
        SpanStyle(
            color = if (supportsRanges) ResumableYes else ResumableNo,
            fontWeight = FontWeight.SemiBold,
        ),
    ) {
        append(if (supportsRanges) "Resumable: Yes" else "Resumable: No")
    }
}

/** Compact green/red dot shown on a downloading row. */
@Composable
fun ResumableDot(supportsRanges: Boolean, modifier: Modifier = Modifier) {
    val description = if (supportsRanges) "Resumable" else "Not resumable"
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .size(8.dp)
            .background(
                color = if (supportsRanges) ResumableYes else ResumableNo,
                shape = CircleShape,
            )
            .semantics { contentDescription = description },
    )
}
