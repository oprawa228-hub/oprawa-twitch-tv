package com.oprawa.twitchhome.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.oprawa.twitchhome.R

@Composable
internal fun TwitchMark(size: Dp, description: String? = "Twitch") {
    Image(painterResource(R.drawable.twitch_square), description,
        Modifier.size(size).clip(RoundedCornerShape(22)))
}
