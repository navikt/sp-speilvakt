package no.nav.helse.slack

import java.time.Instant

/** Sammendragene fra morgenmeldingen, til nettsiden. De har bare tall og alder, aldri navn eller lenker. */
data class Vaktstatus(
    val sammendrag: List<String>,
    val oppdatert: Instant,
)

private val emojikode = Regex(":[a-z0-9_+-]+:")
private val mellomrom = Regex("\\s+")

/** Fjerner fet skrift og emojikoder, så sammendraget kan vises som vanlig tekst. */
internal fun utenSlackformatering(sammendrag: String) =
    sammendrag
        .replace(emojikode, "")
        .replace("*", "")
        .replace(mellomrom, " ")
        .trim()
