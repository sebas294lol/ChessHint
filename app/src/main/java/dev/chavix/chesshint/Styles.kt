package dev.chavix.chesshint

/**
 * How much a style likes each move property. Positive values are attractive, negative ones are avoided.
 * These numbers are a hand-made caricature of a style, NOT learned from anyone's games.
 */
data class Weights(
    val capture: Float = 0f,
    val check: Float = 0f,
    val sacrifice: Float = 0f,
    val pawnPush: Float = 0f,
    val castle: Float = 0f,
    val trade: Float = 0f,
    val quiet: Float = 0f,
    val centralize: Float = 0f,
    val nearEnemyKing: Float = 0f,
    val kingWalk: Float = -0.6f,
    val development: Float = 0f
) {
    fun score(f: MoveFeatures): Float =
        capture * f.capture + check * f.check + sacrifice * f.sacrifice + pawnPush * f.pawnPush +
            castle * f.castle + trade * f.trade + quiet * f.quiet + centralize * f.centralize +
            nearEnemyKing * f.nearEnemyKing + kingWalk * f.kingWalk + development * f.development
}

/** [tolerance]: how many centipawns worse than the engine's best a move may be and still be considered. */
data class Style(val tolerance: Int, val weights: Weights)

enum class Mode { NORMAL, ELO, STRATEGY, PLAYER, BRILLIANT }

enum class StrategyKind { ATTACK, POSITIONAL, TRADE, GAMBIT, STALEMATE }

class Persona(val id: String, val name: String, val emoji: String, val tagline: String, val style: Style)

class Strategy(val kind: StrategyKind, val name: String, val emoji: String, val tagline: String, val style: Style)

object Personas {
    val all: List<Persona> = listOf(
        Persona(
            "carlsen", "Magnus", "\uD83E\uDDD4", "universal: aprieta con calma y busca finales",
            Style(20, Weights(quiet = 0.6f, trade = 0.4f, centralize = 0.4f, sacrifice = -0.5f, capture = 0.1f,
                pawnPush = 0.1f, castle = 0.3f, development = 0.3f))
        ),
        Persona(
            "fischer", "Fischer", "\u265F\uFE0F", "preciso y directo, centro y desarrollo",
            Style(12, Weights(capture = 0.3f, development = 0.5f, centralize = 0.5f, castle = 0.4f,
                pawnPush = 0.3f, quiet = 0.2f, sacrifice = -0.2f))
        ),
        Persona(
            "nakamura", "Hikaru", "\u26A1", "agresivo y táctico, juega rápido y presiona",
            Style(50, Weights(check = 0.7f, capture = 0.5f, nearEnemyKing = 0.5f, sacrifice = 0.3f,
                pawnPush = 0.3f, trade = -0.1f, development = 0.2f))
        ),
        Persona(
            "tal", "Tal", "\uD83C\uDFA9", "el mago: sacrificios y ataque al rey",
            Style(120, Weights(sacrifice = 1.0f, check = 0.8f, nearEnemyKing = 0.7f, capture = 0.3f,
                quiet = -0.3f, development = 0.2f))
        ),
        Persona(
            "capablanca", "Capablanca", "\uD83D\uDC8E", "simple y claro, cambia piezas y gana finales",
            Style(18, Weights(trade = 0.7f, quiet = 0.4f, centralize = 0.5f, sacrifice = -0.8f, check = -0.2f,
                castle = 0.2f, development = 0.2f))
        ),
        Persona(
            "karpov", "Karpov", "\uD83D\uDC0D", "asfixia posicional, pocas concesiones",
            Style(20, Weights(quiet = 0.7f, centralize = 0.5f, sacrifice = -0.6f, trade = 0.2f,
                pawnPush = -0.1f, castle = 0.3f, development = 0.2f))
        ),
        Persona(
            "kasparov", "Kasparov", "\uD83D\uDD25", "iniciativa dinámica y ataque",
            Style(45, Weights(check = 0.4f, capture = 0.3f, pawnPush = 0.4f, nearEnemyKing = 0.4f,
                sacrifice = 0.3f, development = 0.4f, centralize = 0.2f))
        )
    )
}

object Strategies {
    val all: List<Strategy> = listOf(
        Strategy(
            StrategyKind.ATTACK, "Ataque", "\u2694\uFE0F", "jaques, capturas y piezas cerca del rey rival",
            Style(70, Weights(check = 0.7f, capture = 0.4f, nearEnemyKing = 0.6f, pawnPush = 0.3f,
                sacrifice = 0.3f, quiet = -0.2f, development = 0.3f))
        ),
        Strategy(
            StrategyKind.POSITIONAL, "Posicional", "\uD83E\uDDF1", "jugadas tranquilas, centro y desarrollo",
            Style(25, Weights(quiet = 0.6f, centralize = 0.5f, development = 0.3f, castle = 0.3f,
                sacrifice = -0.6f, check = -0.2f))
        ),
        Strategy(
            StrategyKind.TRADE, "Cambios", "\uD83E\uDD1D", "simplifica: cambia piezas, evita riesgos",
            Style(30, Weights(trade = 0.9f, capture = 0.3f, sacrifice = -0.8f, check = -0.1f))
        ),
        Strategy(
            StrategyKind.GAMBIT, "Gambito", "\uD83C\uDFAD", "libro de gambitos y luego sacrificios por iniciativa",
            Style(130, Weights(sacrifice = 1.0f, development = 0.5f, check = 0.3f, pawnPush = 0.4f,
                nearEnemyKing = 0.3f, capture = 0.1f))
        ),
        Strategy(
            StrategyKind.STALEMATE, "Ahogado", "\uD83E\uDD10",
            "busca el rey ahogado (tablas) si vas peor; si no, la mejor defensa",
            Style(15, Weights(quiet = 0.2f, sacrifice = -0.3f))
        )
    )
}

object Elo {
    /** Range accepted by Stockfish's UCI_Elo option (versions 16 and 17). */
    const val MIN = 1320
    const val MAX = 3190
    val presets = listOf(1350, 1600, 1900, 2200, 2500, 2800)
}

object Analysis {
    val presetsMs = listOf(600, 1200, 2500)
}

/** User settings. Exactly one [mode] is active; the other sections keep their last value but are not used. */
data class Config(
    val mode: Mode = Mode.NORMAL,
    val elo: Int = 1900,
    val personaIndex: Int = 0,
    val strategyIndex: Int = 0,
    val gambitId: String? = null, // null = automatic: the first book gambit that fits the position
    val analysisMs: Int = 1200
) {
    val persona: Persona get() = Personas.all[personaIndex.coerceIn(0, Personas.all.size - 1)]
    val strategy: Strategy get() = Strategies.all[strategyIndex.coerceIn(0, Strategies.all.size - 1)]

    /** The gambit id only when it is a book line for [playerWhite]; otherwise automatic (null). */
    fun normalized(playerWhite: Boolean): Config =
        if (gambitId != null && OpeningBook.linesFor(playerWhite).none { it.id == gambitId }) copy(gambitId = null) else this

    /** Short text for the status line. */
    fun describe(): String = when (mode) {
        Mode.NORMAL -> "Normal: mejor jugada"
        Mode.ELO -> "ELO $elo"
        Mode.STRATEGY -> "Estrategia: ${strategy.name}"
        Mode.PLAYER -> "Jugador: ${persona.name}"
        Mode.BRILLIANT -> "Cazador de brillantes"
    }
}
