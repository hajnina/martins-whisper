package com.martins.whisper.overlay

import com.martins.whisper.dictation.DictationState

/** Which M3 expressive polygon the bubble body takes. Mapped to MaterialShapes in BubbleContent. */
enum class BubbleShape { Circle, Cookie, Clover, Scallop, Oval, Burst }

/** Colour roles resolved against MaterialTheme.colorScheme at draw time: no ARGB constants here. */
enum class ColorRole {
    PrimaryContainer, OnPrimaryContainer,
    Primary, OnPrimary,
    SecondaryContainer, OnSecondaryContainer,
    TertiaryContainer, OnTertiaryContainer,
    Tertiary, OnTertiary,
    ErrorContainer, OnErrorContainer,
}

enum class BubbleGlyph { Mic, Check, Cross }

data class BubbleSpec(
    val shape: BubbleShape,
    val container: ColorRole,
    val content: ColorRole,
    val glyph: BubbleGlyph,
    val contentDescription: String,
    /** Body spins on the frame clock (loading, transcribing). */
    val spins: Boolean = false,
    /** The fluid water ring is drawn (needs [BubbleShape.Circle]). */
    val fluid: Boolean = false,
)

/** Pure DictationState -> bubble look. */
object BubbleSpecs {

    const val DESCRIPTION_HIDDEN = "Dictation bubble hidden, tap to restore"

    fun of(state: DictationState): BubbleSpec = when (state) {
        is DictationState.Idle -> BubbleSpec(
            BubbleShape.Circle, ColorRole.PrimaryContainer, ColorRole.OnPrimaryContainer,
            BubbleGlyph.Mic, "Tap to dictate", fluid = true,
        )
        is DictationState.Loading -> BubbleSpec(
            BubbleShape.Cookie, ColorRole.TertiaryContainer, ColorRole.OnTertiaryContainer,
            BubbleGlyph.Mic, state.label.ifBlank { "Loading model…" }, spins = true,
        )
        is DictationState.Recording -> BubbleSpec(
            BubbleShape.Circle, ColorRole.Primary, ColorRole.OnPrimary,
            BubbleGlyph.Mic, "Listening; tap to stop", fluid = true,
        )
        is DictationState.Processing -> BubbleSpec(
            BubbleShape.Clover, ColorRole.SecondaryContainer, ColorRole.OnSecondaryContainer,
            BubbleGlyph.Mic, "Transcribing…", spins = true,
        )
        is DictationState.Success -> BubbleSpec(
            BubbleShape.Scallop, ColorRole.Tertiary, ColorRole.OnTertiary,
            BubbleGlyph.Check, state.message,
        )
        is DictationState.Copied -> BubbleSpec(
            BubbleShape.Scallop, ColorRole.TertiaryContainer, ColorRole.OnTertiaryContainer,
            BubbleGlyph.Mic, state.message,
        )
        is DictationState.NothingHeard -> BubbleSpec(
            BubbleShape.Oval, ColorRole.SecondaryContainer, ColorRole.OnSecondaryContainer,
            BubbleGlyph.Mic, state.message,
        )
        is DictationState.Error -> BubbleSpec(
            BubbleShape.Burst, ColorRole.ErrorContainer, ColorRole.OnErrorContainer,
            BubbleGlyph.Cross, "Error: ${state.message}",
        )
    }

    /** Motion sensors run only while dictating: recording, through transcribing until the result shows. */
    fun isDictating(state: DictationState): Boolean =
        state is DictationState.Recording || state is DictationState.Processing
}
