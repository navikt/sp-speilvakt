package no.nav.helse

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.helse.model.Overstyring
import no.nav.helse.slack.SlackUpdater
import no.nav.helse.slack.SpeilvaktSlack
import org.junit.jupiter.api.Test

internal class SpeilvaktMediatorTest : AbstractVaktplanTest() {
    @Test
    fun `same day override updates slackGroup`() {
        val slackClient = mockk<SpeilvaktSlack>(relaxUnitFun = true)

        val mediator =
            SpeilvaktMediator(
                slackUpdater = SlackUpdater(testklokke(START_DATE), slackClient, vaktplan(), lagInnmeldingsoversikt()),
                vaktplan = vaktplan(),
            )
        mediator.override(listOf(Overstyring(START_DATE, listOf("Sondre"))))
        verify { slackClient.updateSpeilvaktGroup(any()) }
    }

    @Test
    fun `not same day override does not trigger update to slackGroup`() {
        val slackClient = mockk<SpeilvaktSlack>()
        every { slackClient.updateSpeilvaktGroup(any()) } returns Unit

        val mediator =
            SpeilvaktMediator(
                slackUpdater = SlackUpdater(testklokke(START_DATE), slackClient, vaktplan(), lagInnmeldingsoversikt()),
                vaktplan = vaktplan(),
            )
        mediator.override(listOf(Overstyring(START_DATE.plusDays(1), listOf("Sondre"))))
        verify(exactly = 0) { slackClient.updateSpeilvaktGroup(any()) }
    }

    @Test
    fun `oppdaterer Slack én gang per dag, etter at alle endringene er gjort`() {
        val slackUpdater = mockk<SlackUpdater>(relaxed = true)
        val vaktplan = vaktplan()
        val før = vaktplan.teamFor(START_DATE)

        SpeilvaktMediator(slackUpdater, vaktplan).override(
            listOf(
                Overstyring(START_DATE, listOf("David")),
                Overstyring(START_DATE, listOf("Cecilie")),
            ),
        )

        verify(exactly = 1) { slackUpdater.handleOverride(START_DATE, før) }
    }
}
