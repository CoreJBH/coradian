package com.corejbh.coradian.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.Mono

/**
 * The one transient message the app shows: a saved note, an imported vault, a
 * download that failed. It floats above the input pill, in the same cyan-on-black
 * as everything else, and disappears on its own.
 */
@Composable
fun MessageBanner(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Ink.PanelRaised, RoundedCornerShape(4.dp))
            .border(1.dp, Ink.BorderBright, RoundedCornerShape(4.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(5.dp).background(Ink.Cyan, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(
            message,
            style = TextStyle(fontFamily = Mono, fontSize = 11.5.sp, lineHeight = 17.sp),
            color = Ink.Cyan
        )
    }
}
