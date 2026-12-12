// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.latin.utils.SubtypeLocaleUtils.displayName
import helium314.keyboard.latin.utils.SubtypeSettings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.voice.VoiceSetupActivity
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.settings.screens.gesturedata.END_DATE_EPOCH_MILLIS
import helium314.keyboard.settings.screens.gesturedata.TWO_WEEKS_IN_MILLIS

@Composable
fun MainSettingsScreen(
    onClickAbout: () -> Unit,
    onClickTextCorrection: () -> Unit,
    onClickPreferences: () -> Unit,
    onClickToolbar: () -> Unit,
    onClickGestureTyping: () -> Unit,
    onClickDataGathering: () -> Unit,
    onClickAdvanced: () -> Unit,
    onClickAppearance: () -> Unit,
    onClickLanguage: () -> Unit,
    onClickLayouts: () -> Unit,
    onClickDictionaries: () -> Unit,
    onClickBack: () -> Unit,
    onClickClipboard: () -> Unit = {},
    onClickEmoji: () -> Unit = {},
) {
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.board_settings_title),
        settings = emptyList(),
    ) {
        val enabledSubtypes = SubtypeSettings.getEnabledSubtypes(true)
        val ctx = LocalContext.current
        Scaffold(containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SettingsCard {
                    Preference(stringResource(R.string.language_and_layouts_title), onClickLanguage,
                        description = enabledSubtypes.joinToString(", ") { it.displayName() }, icon = R.drawable.ic_settings_languages)
                    Preference(stringResource(R.string.settings_screen_preferences), onClickPreferences, icon = R.drawable.ic_settings_preferences)
                    Preference(stringResource(R.string.board_theme), onClickAppearance, icon = R.drawable.ic_settings_appearance)
                }
                SettingsCard {
                    Preference(stringResource(R.string.settings_screen_correction), onClickTextCorrection, icon = R.drawable.ic_settings_correction)
                    Preference(stringResource(R.string.settings_screen_gesture), onClickGestureTyping, icon = R.drawable.ic_settings_gesture)
                    Preference(stringResource(R.string.board_voice), { VoiceSetupActivity.open(ctx) }, icon = R.drawable.sym_keyboard_voice_rounded)
                    Preference(stringResource(R.string.panel_emoji_media), onClickEmoji, icon = R.drawable.ic_emoji_smileys_emotion)
                }
                SettingsCard {
                    Preference(stringResource(R.string.settings_category_clipboard_history), onClickClipboard, icon = R.drawable.sym_keyboard_clipboard_rounded)
                    Preference(stringResource(R.string.dictionary_settings_category), onClickDictionaries, icon = R.drawable.ic_dictionary)
                }
                SettingsCard {
                    Preference(stringResource(R.string.settings_screen_toolbar), onClickToolbar, icon = R.drawable.ic_settings_toolbar)
                    Preference(stringResource(R.string.settings_screen_secondary_layouts), onClickLayouts, icon = R.drawable.ic_ime_switcher)
                    if (JniUtils.sHaveGestureLib && System.currentTimeMillis() < END_DATE_EPOCH_MILLIS + TWO_WEEKS_IN_MILLIS)
                        Preference(stringResource(R.string.gesture_data_screen), onClickDataGathering, icon = R.drawable.ic_settings_gesture)
                    Preference(stringResource(R.string.settings_screen_advanced), onClickAdvanced, icon = R.drawable.ic_settings_advanced)
                    Preference(stringResource(R.string.settings_screen_about), onClickAbout, icon = R.drawable.ic_settings_about)
                }
            }
        }
    }
}

@Composable
internal fun SettingsCard(content: @Composable () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Preview
@Composable
private fun PreviewScreen() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            MainSettingsScreen({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
    }
}
