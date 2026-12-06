package org.blaykie.nativeapp

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

@Composable
internal fun BlaykieLogo(size: Dp, modifier: Modifier = Modifier, contentDescription: String? = "Blaykie") {
    Image(painter = painterResource(R.drawable.blaykie_logo), contentDescription = contentDescription,
        modifier = modifier.size(size), contentScale = ContentScale.Fit)
}
