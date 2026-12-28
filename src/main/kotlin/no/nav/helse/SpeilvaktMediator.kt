package no.nav.helse

import no.nav.helse.model.Overstyring
import no.nav.helse.model.TOM_SPEILVAKT
import no.nav.helse.model.Vaktplan
import no.nav.helse.slack.SlackUpdater
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.LocalDate

open class SpeilvaktMediator(
    private val slackUpdater: SlackUpdater,
    private val vaktplan: Vaktplan,
    private val bøtte: Bøtte = object : Bøtte {},
) {
    private val logger: Logger = LoggerFactory.getLogger("speilvakt-mediator")

    fun override(overstyringer: List<Overstyring>) {
        logger.info("Overriding the following overstyringer: $overstyringer")
        // Sjekkes før noe lagres, så en ugyldig endring ikke stopper midt i lista
        require(overstyringer.all { it.speilvakt.isNotEmpty() }) { TOM_SPEILVAKT }
        val før = overstyringer.map { it.date }.distinct().associateWith { vaktplan.teamFor(it) }
        overstyringer.forEach { overstyring ->
            vaktplan.override(overstyring.speilvakt, overstyring.date)
        }
        bøtte.lagreDagbestemmelser(vaktplan.dagbestemmelserSomJson())
        // Én gang per dag, så flere endringer samme dag gir én oppdatering i Slack
        før.forEach { (dato, speilvaktFør) -> slackUpdater.handleOverride(dato, speilvaktFør) }
        logger.info("Completed override of the following overstyringer: $overstyringer")
    }

    fun update() {
        slackUpdater.update()
    }

    fun teamFor(date: LocalDate) = vaktplan.teamFor(date)

    open fun kalender(span: Pair<LocalDate, LocalDate>) = vaktplan.kalender(span)

    fun kalenderMedStatus(span: Pair<LocalDate, LocalDate>): VaktplanMedStatusDto {
        val kalender = kalender(span)
        return VaktplanMedStatusDto(kalender.personer, kalender.days, slackUpdater.status?.let(::StatusDto))
    }
}
