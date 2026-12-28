package no.nav.helse

import no.nav.helse.model.Day
import no.nav.helse.model.MemberDto
import no.nav.helse.slack.Vaktstatus
import java.time.Instant

/** Svaret på GET /vaktplan: kalenderen og statusen fra morgenmeldingen. */
data class VaktplanMedStatusDto(
    val personer: List<MemberDto>,
    val days: List<Day>,
    /** Null i noen sekunder etter oppstart, til appen har laget den første statusen */
    val status: StatusDto?,
) {
    fun json(): String = mapper.writeValueAsString(this)
}

/** Sammendragene fra morgenmeldingen, med bare antall og alder, aldri navn eller lenker. */
data class StatusDto(
    val sammendrag: List<String>,
    val oppdatert: Instant,
) {
    constructor(status: Vaktstatus) : this(status.sammendrag, status.oppdatert)
}
