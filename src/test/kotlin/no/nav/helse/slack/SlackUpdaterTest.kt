package no.nav.helse.slack

import no.nav.helse.AbstractVaktplanTest
import no.nav.helse.AbstractVaktplanTest.Companion.tidspunkt
import no.nav.helse.innmeldinger.Innmelding
import no.nav.helse.innmeldinger.Jiraoversikt
import no.nav.helse.model.Workday
import no.nav.helse.slack.SpeilvaktSlack.Companion.manglerSpeilvaktTekst
import no.nav.helse.slack.SpeilvaktSlack.Companion.medSammendrag
import no.nav.helse.slack.SpeilvaktSlack.Companion.medSammendragFra
import no.nav.helse.slack.SpeilvaktSlack.Companion.morgenmeldingUtenSpeilvaktTekst
import no.nav.helse.slack.SpeilvaktSlack.Companion.morgenmeldingstekst
import no.nav.helse.slack.SpeilvaktSlack.Companion.toPostText
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class SlackUpdaterTest : AbstractVaktplanTest() {
    @Test
    fun `poster morgenmelding, gruppe og oversikt én gang på en arbeidsdag`() {
        val slack = FakeSpeilvaktSlack()
        val oversikt = lagInnmeldingsoversikt()
        val testklokke = MutableClock(tidspunkt(7, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), oversikt)

        updater.update()
        assertEquals(0, slack.postedeMorgenmeldinger.size)

        testklokke += Duration.ofHours(1)
        updater.update()
        updater.update()
        testklokke += Duration.ofMinutes(10)
        updater.update()

        assertEquals(listOf(DESEMBER_27), slack.postedeMorgenmeldinger)
        assertEquals(1, slack.gruppeoppdateringer)
        assertEquals(listOf(slack.ts(DESEMBER_27) to oversikt.lag(tidspunkt(8, 27, 12))), slack.oversikter)
        assertEquals(emptyList(), slack.oppdateringer)
    }

    @Test
    fun `oppdaterer oversikten når en sak blir løst`() {
        val slack = FakeSpeilvaktSlack()
        val kilde = FakeInnmeldingskilde(listOf(innmelding()))
        val oversikt = lagInnmeldingsoversikt(kilde)
        val testklokke = MutableClock(tidspunkt(8, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), oversikt)
        updater.update()

        kilde.innmeldinger = listOf(innmelding("checked"))
        testklokke += Duration.ofMinutes(1)
        updater.update()

        assertEquals(listOf(slack.oversiktTs(DESEMBER_27) to oversikt.lag(testklokke.instant())), slack.oppdateringer)
        assertEquals(1, slack.oversikter.size)
    }

    @Test
    fun `oppdaterer oversikten etter omstart`() {
        val slack = FakeSpeilvaktSlack()
        SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt()).update()

        val testklokke = MutableClock(tidspunkt(10, 27, 12))
        val oversikt = lagInnmeldingsoversikt(FakeInnmeldingskilde(listOf(innmelding())))
        val etterOmstart = SlackUpdater(testklokke, slack, vaktplan(), oversikt)
        etterOmstart.update()
        etterOmstart.update()

        assertEquals(1, slack.oversikter.size)
        assertEquals(listOf(slack.oversiktTs(DESEMBER_27) to oversikt.lag(testklokke.instant())), slack.oppdateringer)
    }

    @Test
    fun `poster oversikten på nytt når den er slettet`() {
        val slack = FakeSpeilvaktSlack()
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt())
        updater.update()

        slack.slettOversikter()
        updater.update()
        updater.update()

        assertEquals(2, slack.oversikter.size)
        assertEquals(1, slack.postedeMorgenmeldinger.size)
    }

    @Test
    fun `oppdaterer oversikten også om kvelden og natta`() {
        val slack = FakeSpeilvaktSlack()
        val kilde = FakeInnmeldingskilde()
        val oversikt = lagInnmeldingsoversikt(kilde)
        val testklokke = MutableClock(tidspunkt(15, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), oversikt)
        updater.update()

        kilde.innmeldinger = listOf(innmelding())
        testklokke += Duration.ofHours(8)
        updater.update()

        assertEquals(listOf(slack.oversiktTs(DESEMBER_27) to oversikt.lag(testklokke.instant())), slack.oppdateringer)
    }

    @Test
    fun `poster ikke ny melding etter kl 20`() {
        val slack = FakeSpeilvaktSlack()
        val updater = SlackUpdater(MutableClock(tidspunkt(20, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt())

        updater.update()

        assertEquals(0, slack.postedeMorgenmeldinger.size)
        assertEquals(0, slack.gruppeoppdateringer)
        assertEquals(0, slack.oversikter.size)
    }

    @Test
    fun `tagger bare speilvakt mellom kl 8 og 16`() {
        val slack = FakeSpeilvaktSlack()
        val testklokke = MutableClock(tidspunkt(16, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), lagInnmeldingsoversikt())

        updater.update()
        testklokke.nyttTidspunkt(15, 28, 12)
        updater.update()

        assertEquals(listOf(DESEMBER_27, LocalDate.of(2022, 12, 28)), slack.postedeMorgenmeldinger)
        assertEquals(listOf(false, true), slack.taggetMorgenmelding)
    }

    @Test
    fun `endring samme dag redigeres inn i morgenmeldingen, og de nye tagges i tråden`() {
        val slack = FakeSpeilvaktSlack()
        val vaktplan = vaktplan()
        val updater = SlackUpdater(MutableClock(tidspunkt(10, 27, 12)), slack, vaktplan, lagInnmeldingsoversikt(FakeInnmeldingskilde(listOf(innmelding()))))
        updater.update()
        updater.update()

        val før = vaktplan.teamFor(DESEMBER_27)
        vaktplan.override(listOf("David", "Sondre"), DESEMBER_27)
        updater.handleOverride(DESEMBER_27, før)

        assertEquals(1, slack.postedeMorgenmeldinger.size)
        assertEquals(
            listOf(
                ":pilot: :small_airplane: Speilvakt 27. December: <@slackid-David>, <@slackid-Sondre>",
                ":inbox_tray: *1 åpen vaktsak:* 1 ikke tatt. Den er 1 arbeidsdag gammel.",
                ":hammer_and_wrench: <https://speilvakt.ansatt.nav.no|Endre speilvakt> · " +
                    ":book: <https://sas-whiteboard.ansatt.nav.no/speilvakt.html|Rutinen for speilvakt> · " +
                    ":grafana: <https://grafana.nav.cloud.nais.io/d/speilvakt/speilvakt?from=now-24h&to=now&timezone=browser&var-datasource=000000021&refresh=1m|Dashboard for speilvakt>",
            ),
            slack.morgenmeldingsoppdateringer
                .last()
                .second
                .lines(),
        )
        assertEquals(listOf(slack.ts(DESEMBER_27) to ":pilot: Speilvakt er endret. <@slackid-David> har vakt nå :thanks:"), slack.trådsvar)
        assertEquals(2, slack.gruppeoppdateringer)
    }

    @Test
    fun `tagger ikke nye speilvakter i tråden etter kl 16`() {
        val slack = FakeSpeilvaktSlack()
        val vaktplan = vaktplan()
        val updater = SlackUpdater(MutableClock(tidspunkt(16, 27, 12)), slack, vaktplan, lagInnmeldingsoversikt())
        updater.update()

        val før = vaktplan.teamFor(DESEMBER_27)
        vaktplan.override(listOf("David"), DESEMBER_27)
        updater.handleOverride(DESEMBER_27, før)

        assertTrue(
            slack.morgenmeldingsoppdateringer
                .single()
                .second
                .contains(": David\n"),
        )
        assertEquals(emptyList(), slack.trådsvar)
    }

    @Test
    fun `endring før morgenmeldingen er postet, kommer med i morgenmeldingen`() {
        val slack = FakeSpeilvaktSlack()
        val vaktplan = vaktplan()
        val testklokke = MutableClock(tidspunkt(7, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan, lagInnmeldingsoversikt())

        val før = vaktplan.teamFor(DESEMBER_27)
        vaktplan.override(listOf("David"), DESEMBER_27)
        updater.handleOverride(DESEMBER_27, før)
        testklokke.nyttTidspunkt(8, 27, 12)
        updater.update()

        assertEquals(emptyList(), slack.morgenmeldingsoppdateringer)
        assertEquals(emptyList(), slack.trådsvar)
        assertTrue(slack.finnMorgenmelding(DESEMBER_27)!!.tekst.contains(": <@slackid-David>\n"))
    }

    @Test
    fun `tar igjen morgenmeldingen når appen starter etter kl 8`() {
        val slack = FakeSpeilvaktSlack()
        val updater = SlackUpdater(MutableClock(tidspunkt(15, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt())

        updater.update()

        assertEquals(listOf(DESEMBER_27), slack.postedeMorgenmeldinger)
        assertEquals(1, slack.gruppeoppdateringer)
        assertEquals(1, slack.oversikter.size)
    }

    @Test
    fun `poster ikke på nytt etter omstart når morgenmeldingen og oversikten finnes`() {
        val slack = FakeSpeilvaktSlack()
        SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt()).update()

        val etterOmstart = SlackUpdater(MutableClock(tidspunkt(10, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt())
        etterOmstart.update()

        assertEquals(1, slack.postedeMorgenmeldinger.size)
        assertEquals(1, slack.gruppeoppdateringer)
        assertEquals(1, slack.oversikter.size)
    }

    @Test
    fun `poster manglende oversikt i tråden til morgenmeldingen som finnes`() {
        val slack = FakeSpeilvaktSlack()
        val utenTilgang = lagInnmeldingsoversikt(FakeInnmeldingskilde(feil = RuntimeException("not_in_channel")))
        SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), utenTilgang).update()
        assertEquals(0, slack.oversikter.size)

        val oversikt = lagInnmeldingsoversikt()
        SlackUpdater(MutableClock(tidspunkt(10, 27, 12)), slack, vaktplan(), oversikt).update()

        assertEquals(1, slack.postedeMorgenmeldinger.size)
        assertEquals(listOf(slack.ts(DESEMBER_27) to oversikt.lag(tidspunkt(10, 27, 12))), slack.oversikter)
    }

    @Test
    fun `feil i oversikten stopper ikke morgenmeldingen og blir prøvd på nytt`() {
        val slack = FakeSpeilvaktSlack()
        val kilde = FakeInnmeldingskilde(feil = RuntimeException("not_in_channel"))
        val testklokke = MutableClock(tidspunkt(8, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), lagInnmeldingsoversikt(kilde))

        updater.update()
        updater.update()

        assertEquals(1, slack.postedeMorgenmeldinger.size)
        assertEquals(1, slack.gruppeoppdateringer)
        assertEquals(0, slack.oversikter.size)
        assertEquals(2, slack.søkEtterMorgenmelding)
    }

    @Test
    fun `poster ikke morgenmeldingen når gruppa ikke kan oppdateres, og prøver igjen neste gang`() {
        val slack = FakeSpeilvaktSlack(feilVedGruppeoppdatering = RuntimeException("ratelimited"))
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt())

        updater.update()
        assertEquals(0, slack.postedeMorgenmeldinger.size)

        slack.feilVedGruppeoppdatering = null
        updater.update()
        updater.update()

        assertEquals(listOf(DESEMBER_27), slack.postedeMorgenmeldinger)
        assertEquals(1, slack.oversikter.size)
    }

    @Test
    fun `poster ingenting når det ikke går å se etter morgenmeldingen`() {
        val slack = FakeSpeilvaktSlack(feilVedSøk = RuntimeException("missing_scope"))
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt())

        updater.update()

        assertEquals(0, slack.postedeMorgenmeldinger.size)
        assertEquals(0, slack.gruppeoppdateringer)
        assertEquals(0, slack.oversikter.size)
    }

    @Test
    fun `poster oversikten hver dag, men tagger og oppdaterer gruppa bare på arbeidsdager med speilvakt`() {
        val slack = FakeSpeilvaktSlack()
        val testklokke = MutableClock(tidspunkt(7, 23, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), lagInnmeldingsoversikt())

        listOf(23, 24, 25, 26, 27).forEach { dag ->
            testklokke.nyttTidspunkt(8, dag.toLong(), 12)
            updater.update()
            updater.update()
        }

        // 24. er lørdag, 25. søndag og 1. juledag, 26. 2. juledag
        val fridager = listOf(24, 25, 26).map { LocalDate.of(2022, 12, it) }
        assertEquals(listOf(LocalDate.of(2022, 12, 23), DESEMBER_27), slack.postedeMorgenmeldinger)
        assertEquals(fridager, slack.morgenmeldingerUtenSpeilvakt)
        assertEquals(2, slack.gruppeoppdateringer)
        assertEquals(5, slack.oversikter.size)
    }

    @Test
    fun `tagger forrige speilvakt i morgenmeldingen og lar gruppa være når ingen har speilvakt`() {
        val slack = FakeSpeilvaktSlack()
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(medSpeilvakt = false), lagInnmeldingsoversikt())

        updater.update()

        assertEquals(emptyList(), slack.postedeMorgenmeldinger)
        assertEquals(listOf(DESEMBER_27), slack.morgenmeldingerUtenSpeilvakt)
        assertEquals(listOf(true), slack.taggetManglerVakt)
        assertEquals(0, slack.gruppeoppdateringer)
        assertEquals(1, slack.oversikter.size)
    }

    @Test
    fun `tagger ikke på fridager`() {
        val slack = FakeSpeilvaktSlack()
        SlackUpdater(MutableClock(tidspunkt(8, 24, 12)), slack, vaktplan(), lagInnmeldingsoversikt()).update()

        assertEquals(listOf(LocalDate.of(2022, 12, 24)), slack.morgenmeldingerUtenSpeilvakt)
        assertEquals(emptyList(), slack.taggetManglerVakt)
    }

    @Test
    fun `teksten tagger gruppa bare når den skal`() {
        val dato = LocalDate.of(2022, 12, 27)
        assertTrue(manglerSpeilvaktTekst(dato, "S1").contains("<!subteam^S1>"))
        assertFalse(manglerSpeilvaktTekst(dato, null).contains("<!subteam"))
    }

    @Test
    fun `override på en fridag oppdaterer ikke gruppa`() {
        val slack = FakeSpeilvaktSlack()
        val updater = SlackUpdater(MutableClock(tidspunkt(10, 24, 12)), slack, vaktplan(), lagInnmeldingsoversikt())

        updater.handleOverride(LocalDate.of(2022, 12, 24), vaktplan().teamFor(LocalDate.of(2022, 12, 24)))

        assertEquals(0, slack.gruppeoppdateringer)
    }

    @Test
    fun `legger sammendraget inn i morgenmeldingen og oppdaterer det bare når tallene endres`() {
        val slack = FakeSpeilvaktSlack()
        val kilde = FakeInnmeldingskilde()
        val oversikt = lagInnmeldingsoversikt(kilde)
        val testklokke = MutableClock(tidspunkt(8, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), oversikt)

        updater.update()
        updater.update()
        updater.update()
        kilde.innmeldinger = listOf(innmelding())
        updater.update()
        updater.update()

        assertEquals(2, slack.morgenmeldingsoppdateringer.size)
        assertEquals(slack.ts(DESEMBER_27), slack.morgenmeldingsoppdateringer.last().first)
        // Taggene i lista står urørt, og sammendraget kommer rett over lenkene
        assertEquals(
            listOf(
                ":pilot: :small_airplane: Speilvakt 27. December: <@slackid-Morten>, <@slackid-Sondre>",
                ":inbox_tray: *1 åpen vaktsak:* 1 ikke tatt. Den er 1 arbeidsdag gammel.",
                ":hammer_and_wrench: <https://speilvakt.ansatt.nav.no|Endre speilvakt> · " +
                    ":book: <https://sas-whiteboard.ansatt.nav.no/speilvakt.html|Rutinen for speilvakt> · " +
                    ":grafana: <https://grafana.nav.cloud.nais.io/d/speilvakt/speilvakt?from=now-24h&to=now&timezone=browser&var-datasource=000000021&refresh=1m|Dashboard for speilvakt>",
            ),
            slack.morgenmeldingsoppdateringer
                .last()
                .second
                .lines(),
        )
    }

    @Test
    fun `setter sammendraget inn over lenkene, eller bytter ut det som står der`() {
        val morgenmelding = "Speilvakt: <@a>, <@b>\nLenker"
        val medSammendrag = "Speilvakt: <@a>, <@b>\n:inbox_tray: Ny\nLenker"

        assertEquals(medSammendrag, medSammendrag(morgenmelding, ":inbox_tray: Ny"))
        assertEquals(medSammendrag, medSammendrag(medSammendrag.replace("Ny", "Gammel"), ":inbox_tray: Ny"))
        assertEquals("Ingen har speilvakt\n:inbox_tray: Ny\nLenker", medSammendrag("Ingen har speilvakt\nLenker", ":inbox_tray: Ny"))
    }

    @Test
    fun `sammendraget av Jira-sakene står under vaktsakene og byttes ut for seg`() {
        val begge = "Speilvakt\n:inbox_tray: Vakt\n:ticket: Jira\nLenker"

        assertEquals(begge, medSammendrag("Speilvakt\n:ticket: Jira\nLenker", ":inbox_tray: Vakt"))
        assertEquals(begge, medSammendrag(begge.replace("Jira", "Gammel"), ":ticket: Jira"))
        assertEquals("Ny\n:inbox_tray: Vakt\n:ticket: Jira\nLenker2", medSammendragFra(begge, "Ny\nLenker2"))
    }

    @Test
    fun `legger sammendraget av Jira-sakene inn i morgenmeldingen`() {
        val slack = FakeSpeilvaktSlack()
        val jira = Jiraoversikt(FakeInnmeldingskilde(listOf(innmelding())), START_DATE)
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt(), jira)

        updater.update()
        updater.update()

        assertEquals(1, slack.morgenmeldingsoppdateringer.size)
        val linjer =
            slack.morgenmeldingsoppdateringer
                .single()
                .second
                .lines()
        assertEquals(
            listOf(":inbox_tray: *Ingen åpne vaktsaker* :tada:", ":ticket: *1 åpen Jira-sak:* 1 ikke tatt."),
            linjer.subList(1, 3),
        )
    }

    @Test
    fun `holder på sammendragene uten Slack-formatering til nettsiden`() {
        val slack = FakeSpeilvaktSlack()
        val jira = Jiraoversikt(FakeInnmeldingskilde(listOf(innmelding())), START_DATE)
        val testklokke = MutableClock(tidspunkt(8, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), lagInnmeldingsoversikt(), jira)

        updater.update()
        testklokke += Duration.ofSeconds(10)
        updater.update()

        assertEquals(
            Vaktstatus(listOf("Ingen åpne vaktsaker", "1 åpen Jira-sak: 1 ikke tatt."), testklokke.instant()),
            updater.status,
        )
    }

    @Test
    fun `lager statusen til nettsiden etter en omstart om natta, uten å poste i Slack`() {
        val slack = FakeSpeilvaktSlack()
        val jira = Jiraoversikt(FakeInnmeldingskilde(listOf(innmelding())), START_DATE)
        val omstart = tidspunkt(2, 27, 12)
        val updater = SlackUpdater(MutableClock(omstart), slack, vaktplan(), lagInnmeldingsoversikt(), jira)

        updater.update()

        assertEquals(
            Vaktstatus(listOf("Ingen åpne vaktsaker", "1 åpen Jira-sak: 1 ikke tatt."), omstart),
            updater.status,
        )
        assertEquals(emptyList(), slack.postedeMorgenmeldinger)
        assertEquals(emptyList(), slack.oversikter)
    }

    @Test
    fun `fjerner fet skrift og emojikoder også midt i sammendraget`() {
        assertEquals(
            "3 åpne vaktsaker: 1 haster, 1 ikke tatt og 1 under arbeid. Den eldste er 4 arbeidsdager gammel.",
            utenSlackformatering(
                ":inbox_tray: *3 åpne vaktsaker:* :rotating_light: 1 haster, 1 ikke tatt og 1 under arbeid. Den eldste er 4 arbeidsdager gammel.",
            ),
        )
    }

    @Test
    fun `poster Jira-sakene i en egen melding i tråden`() {
        val slack = FakeSpeilvaktSlack()
        val jira = Jiraoversikt(FakeInnmeldingskilde(listOf(innmelding())), START_DATE)
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt(), jira)

        updater.update()

        assertEquals(1, slack.oversikter.size)
        assertEquals(listOf(slack.ts(DESEMBER_27) to jira.lag()), slack.jiraoversikter)
    }

    @Test
    fun `oppdaterer Jira-sakene høyst én gang i minuttet, og bare når de er endret`() {
        val slack = FakeSpeilvaktSlack()
        val kilde = FakeInnmeldingskilde()
        val jira = Jiraoversikt(kilde, START_DATE)
        val testklokke = MutableClock(tidspunkt(8, 27, 12))
        val updater = SlackUpdater(testklokke, slack, vaktplan(), lagInnmeldingsoversikt(), jira)
        updater.update()

        kilde.innmeldinger = listOf(innmelding())
        testklokke += Duration.ofSeconds(50)
        updater.update()
        assertEquals(emptyList(), slack.jiraoppdateringer)

        testklokke += Duration.ofSeconds(10)
        updater.update()
        testklokke += Duration.ofMinutes(1)
        updater.update()

        assertEquals(listOf(slack.jiraoversiktTs(DESEMBER_27) to jira.lag()), slack.jiraoppdateringer)
        assertEquals(1, slack.jiraoversikter.size)
    }

    @Test
    fun `feil i Jira-sakene stopper ikke oversikten over vaktsaker`() {
        val slack = FakeSpeilvaktSlack()
        val jira = Jiraoversikt(FakeInnmeldingskilde(feil = RuntimeException("not_in_channel")), START_DATE)
        val updater = SlackUpdater(MutableClock(tidspunkt(8, 27, 12)), slack, vaktplan(), lagInnmeldingsoversikt(), jira)

        updater.update()

        assertEquals(1, slack.oversikter.size)
        assertEquals(emptyList(), slack.jiraoversikter)
    }

    @Test
    fun `tuller bare én gang per fredag, også etter omstart`() {
        val slack = FakeSpeilvaktSlack()
        val fredag = tidspunkt(9, 23, 12)
        val updater = SlackUpdater(MutableClock(fredag), slack, vaktplan(), lagInnmeldingsoversikt())
        updater.update()
        updater.update()

        SlackUpdater(MutableClock(fredag.plusSeconds(600)), slack, vaktplan(), lagInnmeldingsoversikt()).update()

        assertEquals(listOf(LocalDate.of(2022, 12, 23)), slack.tull)
    }

    @Test
    fun `tuller ikke når det ikke går å se om det er tullet i dag`() {
        val slack = FakeSpeilvaktSlack(feilVedTullesøk = RuntimeException("missing_scope"))
        val updater = SlackUpdater(MutableClock(tidspunkt(9, 23, 12)), slack, vaktplan(), lagInnmeldingsoversikt())

        updater.update()

        assertEquals(emptyList(), slack.tull)
    }

    @Test
    fun `lager riktig tekst for posting til slack`() {
        val dato = START_DATE.plusDays(2)
        val enVaktplan = vaktplan()
        assertEquals("<@slackid-Morten>, <@slackid-Sondre>", (enVaktplan.teamFor(dato) as Workday).toPostText())

        enVaktplan.override(listOf("David", "Sondre"), dato)

        assertEquals("<@slackid-David>, <@slackid-Sondre>", (enVaktplan.teamFor(dato) as Workday).toPostText())
    }
}

private val DESEMBER_27 = LocalDate.of(2022, 12, 27)

private fun innmelding(vararg emojier: String) = Innmelding("1", tidspunkt(9, 26, 12), emojier.associateWith { listOf("U1") })

/** Oppfører seg som kanalen i Slack: husker hva som er postet, også på tvers av omstarter. */
internal class FakeSpeilvaktSlack(
    var feilVedGruppeoppdatering: Exception? = null,
    private val feilVedSøk: Exception? = null,
    private val feilVedTullesøk: Exception? = null,
) : SpeilvaktSlack {
    private val kanal = mutableMapOf<LocalDate, Morgenmelding>()
    val postedeMorgenmeldinger = mutableListOf<LocalDate>()
    val morgenmeldingerUtenSpeilvakt = mutableListOf<LocalDate>()
    val taggetMorgenmelding = mutableListOf<Boolean>()
    val trådsvar = mutableListOf<Pair<String, String>>()
    val taggetManglerVakt = mutableListOf<Boolean>()
    var gruppeoppdateringer = 0
    var søkEtterMorgenmelding = 0
    val oversikter = mutableListOf<Pair<String, String>>()
    val oppdateringer = mutableListOf<Pair<String, String>>()
    val tull = mutableListOf<LocalDate>()
    val jiraoversikter = mutableListOf<Pair<String, String>>()
    val jiraoppdateringer = mutableListOf<Pair<String, String>>()
    val morgenmeldingsoppdateringer = mutableListOf<Pair<String, String>>()

    fun ts(dato: LocalDate) = "ts-$dato"

    fun oversiktTs(dato: LocalDate) = "ts-oversikt-$dato"

    fun jiraoversiktTs(dato: LocalDate) = "ts-jira-$dato"

    fun slettOversikter() = kanal.replaceAll { _, melding -> melding.copy(innmeldingsoversiktTs = null) }

    override fun finnMorgenmelding(dato: LocalDate): Morgenmelding? {
        søkEtterMorgenmelding++
        feilVedSøk?.let { throw it }
        return kanal[dato]
    }

    override fun postSpeilvakt(
        team: Workday,
        tagg: Boolean,
    ): String {
        postedeMorgenmeldinger += team.date
        taggetMorgenmelding += tagg
        kanal[team.date] = Morgenmelding(ts(team.date), innmeldingsoversiktTs = null, tekst = morgenmeldingstekst(team, tagg))
        return ts(team.date)
    }

    override fun postMorgenmeldingUtenSpeilvakt(
        dato: LocalDate,
        manglerVakt: Boolean,
        tagg: Boolean,
    ): String {
        morgenmeldingerUtenSpeilvakt += dato
        if (manglerVakt) taggetManglerVakt += tagg
        kanal[dato] = Morgenmelding(ts(dato), innmeldingsoversiktTs = null, tekst = morgenmeldingUtenSpeilvaktTekst(dato))
        return ts(dato)
    }

    override fun postInnmeldingsoversikt(
        tråd: String,
        tekst: String,
    ): String {
        oversikter += tråd to tekst
        val dato = kanal.entries.single { it.value.ts == tråd }.key
        kanal[dato] = kanal.getValue(dato).copy(innmeldingsoversiktTs = oversiktTs(dato))
        return oversiktTs(dato)
    }

    override fun oppdaterInnmeldingsoversikt(
        ts: String,
        tekst: String,
    ) {
        if (kanal.values.none { it.innmeldingsoversiktTs == ts }) throw RuntimeException("message_not_found")
        oppdateringer += ts to tekst
    }

    override fun postJiraoversikt(
        tråd: String,
        tekst: String,
    ): String {
        jiraoversikter += tråd to tekst
        val dato = kanal.entries.single { it.value.ts == tråd }.key
        kanal[dato] = kanal.getValue(dato).copy(jiraoversiktTs = jiraoversiktTs(dato))
        return jiraoversiktTs(dato)
    }

    override fun oppdaterJiraoversikt(
        ts: String,
        tekst: String,
    ) {
        if (kanal.values.none { it.jiraoversiktTs == ts }) throw RuntimeException("message_not_found")
        jiraoppdateringer += ts to tekst
    }

    override fun oppdaterMorgenmelding(
        ts: String,
        dato: LocalDate,
        tekst: String,
    ) {
        val melding = kanal[dato]?.takeIf { it.ts == ts } ?: throw RuntimeException("message_not_found")
        morgenmeldingsoppdateringer += ts to tekst
        kanal[dato] = melding.copy(tekst = tekst)
    }

    override fun svarITråden(
        tråd: String,
        tekst: String,
    ) {
        trådsvar += tråd to tekst
    }

    override fun harTullet(dato: LocalDate): Boolean {
        feilVedTullesøk?.let { throw it }
        return dato in tull
    }

    override fun tullOgFjas(dato: LocalDate) {
        tull += dato
    }

    override fun updateSpeilvaktGroup(team: Workday) {
        feilVedGruppeoppdatering?.let { throw it }
        gruppeoppdateringer++
    }
}
