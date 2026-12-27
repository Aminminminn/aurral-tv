package com.aurral.tv.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle

/**
 * Text in the theme's style and color. The library's own `Text` draws each one
 * into a picture of its own first, for cards that grow. Nothing grows here, and
 * a row of cards coming in would have a Fire TV make 14 of those in one frame.
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    val content = LocalContentColor.current
    BasicText(
        text,
        modifier,
        style.merge(color = color.takeOrElse { style.color.takeOrElse { content } }, textAlign = textAlign ?: TextAlign.Unspecified),
        onTextLayout,
        overflow,
        maxLines = maxLines,
    )
}
