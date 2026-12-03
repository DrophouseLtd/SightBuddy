package com.example.sightbuddy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sightbuddy.R
import com.example.sightbuddy.core.LanguageStore
import com.example.sightbuddy.ui.DialogWindowTitle
import com.example.sightbuddy.ui.buttonSemantics
import com.example.sightbuddy.ui.theme.Brand
import com.example.sightbuddy.ui.theme.currentBrand

/**
 * The Settings language picker: every language of the app at once, as in
 * onboarding ([LanguageChoiceButton]), each named in itself. Picking another
 * language restarts the app in it, because every resource — strings and the
 * spoken cues alike — is resolved at attach time; the pop-up says so before
 * a choice is made. Picking the current one just closes it.
 */
@Composable
fun LanguagePickerDialog(
    currentLanguage: String,
    highContrast: Boolean,
    whiteMode: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cardBg = when {
        highContrast && whiteMode -> Color.White
        highContrast -> Color.Black
        else -> currentBrand().surface
    }
    val textColor = when {
        highContrast && whiteMode -> Color.Black
        highContrast -> Color.White
        else -> currentBrand().ink
    }
    val secondaryBg = when {
        highContrast && !whiteMode -> Color(0xFF424242)
        highContrast -> Color(0xFFE0E0E0)
        else -> currentBrand().wall
    }
    // The chosen language stands out in high contrast too: the text colour as its background.
    val selectedBg = if (highContrast) textColor else Brand.Sky
    val selectedText = if (highContrast) cardBg else Color.Black

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        DialogWindowTitle(stringResource(R.string.language_title))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(cardBg)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                Text(
                    text = stringResource(R.string.language_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (highContrast) textColor else currentBrand().label,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.language_picker_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor,
                    lineHeight = 26.sp,
                )
                Spacer(modifier = Modifier.height(20.dp))
                // Radio buttons, one under the other: TalkBack says which is
                // selected, and how many there are.
                Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                    LanguageStore.SUPPORTED.forEachIndexed { index, tag ->
                        if (index > 0) Spacer(modifier = Modifier.height(12.dp))
                        LanguageChoiceButton(
                            label = stringResource(LanguageStore.ownNameRes(tag)),
                            selected = tag == currentLanguage,
                            fallbackBg = secondaryBg,
                            fallbackText = textColor,
                            selectedBg = selectedBg,
                            selectedText = selectedText,
                            onClick = { onSelect(tag) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(secondaryBg)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 16.dp)
                        .buttonSemantics(stringResource(R.string.language_switch_cancel)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.language_switch_cancel),
                        color = textColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
