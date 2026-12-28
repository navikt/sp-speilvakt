package no.nav.helse

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.jackson3.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.testing.*
import no.nav.helse.AbstractVaktplanTest.FakeInnmeldingskilde
import no.nav.helse.innmeldinger.Innmeldingsoversikt
import no.nav.helse.model.MemberDto
import no.nav.helse.model.Vaktplan
import no.nav.helse.slack.FakeSpeilvaktSlack
import no.nav.helse.slack.SlackUpdater
import org.intellij.lang.annotations.Language
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal class E2ETest {
    private val startdate = LocalDate.of(2025, 1, 7)

    // Om natta, så appen lager statusen uten å poste morgenmeldingen
    private val klokke = Clock.fixed(Instant.parse("2025-01-07T01:30:00Z"), ZoneId.of("Europe/Oslo"))

    private fun ApplicationTestBuilder.startApp() {
        val personer = listOf(MemberDto("Elias", "slack1"), MemberDto("Jakob", "slack2"), MemberDto("Håkon", "slack3"), MemberDto("Amalie", "slack4"), MemberDto("Margrethe", "slack5"))
        val vaktplan = Vaktplan { personer }
        val slackUpdater = SlackUpdater(klokke, FakeSpeilvaktSlack(), vaktplan, Innmeldingsoversikt(FakeInnmeldingskilde(), startdate))
        slackUpdater.update()
        val mediator =
            object : SpeilvaktMediator(
                slackUpdater = slackUpdater,
                vaktplan = vaktplan,
            ) {
                override fun kalender(span: Pair<LocalDate, LocalDate>) = super.kalender(startdate to startdate.plusDays(14))
            }
        application {
            install(ContentNegotiation) {
                jackson()
            }
            configureRouting(mediator)
        }
    }

    private suspend fun ApplicationTestBuilder.speilvakt(dato: String) =
        jacksonObjectMapper()
            .readTree(client.get("/vaktplan").bodyAsText())["days"]
            .single { it["date"].asString() == dato }["speilvakt"]
            .values()
            .map { it["name"].asString() }
            .toSet()

    @Test
    fun `avviser hele lista når én speilvakt er tom`() =
        testApplication {
            startApp()

            val response =
                client.post("/vaktplan") {
                    contentType(ContentType.Application.Json)
                    setBody(
                        """[{"date": "2025-01-07", "speilvakt": ["Margrethe"]},
                           {"date": "2025-01-08", "speilvakt": []}]""",
                    )
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(emptySet<String>(), speilvakt("2025-01-07"))
        }

    @Test
    fun `vaktplanen har med statusen fra morgenmeldingen`() =
        testApplication {
            startApp()

            val vaktplan = jacksonObjectMapper().readTree(client.get("/vaktplan").bodyAsText())

            assertEquals(listOf("Ingen åpne vaktsaker"), vaktplan["status"]["sammendrag"].values().map { it.asString() })
            assertEquals("2025-01-07T01:30:00Z", vaktplan["status"]["oppdatert"].asString())
        }

    @Test
    fun `speilvakt can be overriden`() =
        testApplication {
            startApp()

            val response =
                client.post("/vaktplan") {
                    contentType(ContentType.Application.Json)
                    setBody(jsonBody)
                }
            assertEquals(HttpStatusCode.OK, response.status)

            assertEquals(setOf("Margrethe", "Håkon", "Amalie", "Elias"), speilvakt("2025-01-07"))
            assertEquals(setOf("Håkon"), speilvakt("2025-01-08"))
        }

    @Language("JSON")
    val jsonBody =
        """
        [
          {
            "date": "2025-01-07",
            "speilvakt": [
              "Margrethe",
              "Håkon",
              "Amalie",
              "Elias"
            ]
          },
          {
            "date": "2025-01-08",
            "speilvakt": [
              "Håkon"
            ]
          }
        ]
        """.trimIndent()
}
