package com.openmate.core.data.repository

import com.google.common.truth.Truth.assertThat
import com.openmate.core.data.mockOpencodeApiClient
import com.openmate.core.data.sync.SyncLogStore
import com.openmate.core.database.ActiveDatabaseProvider
import com.openmate.core.database.DatabaseFactory
import com.openmate.core.database.entity.SessionMessageEntity
import com.openmate.core.database.entity.SyncStateEntity
import com.openmate.core.network.OpencodeApiClient
import com.openmate.core.network.SyncApiClient
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SessionMessageRepositoryImplTest {

    private lateinit var dbProvider: ActiveDatabaseProvider
    private lateinit var repository: SessionMessageRepositoryImpl
    private lateinit var server: MockWebServer
    private lateinit var logStore: SyncLogStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        dbProvider = ActiveDatabaseProvider(RuntimeEnvironment.getApplication(), DatabaseFactory(RuntimeEnvironment.getApplication()))
        dbProvider.setActive(PROFILE_ID)
        val apiClient = mockOpencodeApiClient(server)
        logStore = SyncLogStore()
        repository = SessionMessageRepositoryImpl(
            syncApiClient = SyncApiClient(OkHttpClient(), apiClient),
            dbProvider = dbProvider,
            logStore = logStore,
        )
    }

    @After
    fun tearDown() {
        dbProvider.clearActive()
        DatabaseFactory(RuntimeEnvironment.getApplication()).delete(RuntimeEnvironment.getApplication(), PROFILE_ID)
        server.shutdown()
    }

    @Test
    fun incrementalSync_insertsNewMessagesFromMessagesEndpoint() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"events":[],"maxSeq":5}
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [
                    {
                      "id": "m1",
                      "sessionId": "session-1",
                      "type": "assistant",
                      "timeCreated": 1,
                      "timeUpdated": 1,
                      "data": {
                        "agent": "openmate",
                        "model": {},
                        "content": [],
                        "time": {
                          "created": 1
                        }
                      }
                    }
                  ],
                  "maxSeq": 5
                }
                """.trimIndent(),
            ),
        )
        repository.initSync(SESSION_ID, limit = 30)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [
                    {
                      "id": "m2",
                      "sessionId": "session-1",
                      "type": "user",
                      "timeCreated": 2,
                      "timeUpdated": 2,
                      "data": {
                        "text": "hello"
                      }
                    },
                    {
                      "id": "m3",
                      "sessionId": "session-1",
                      "type": "assistant",
                      "timeCreated": 3,
                      "timeUpdated": 3,
                      "data": {
                        "agent": "openmate",
                        "model": {},
                        "content": [{"type":"text","text":"hi back"}],
                        "time": {"created": 3, "completed": 3},
                        "finish": "stop"
                      }
                    }
                  ],
                  "deletedIds": [],
                  "hasMore": false,
                  "maxSeq": 8
                }
                """.trimIndent(),
            ),
        )

        repository.incrementalSync(SESSION_ID)

        assertThat(dbProvider.getActive().sessionMessageDao().getById("m1")?.id).isEqualTo("m1")
        assertThat(dbProvider.getActive().sessionMessageDao().getById("m2")?.data).contains("hello")
        assertThat(dbProvider.getActive().sessionMessageDao().getById("m3")?.data).contains("hi back")
    }

    @Test
    fun windowQueries_returnRecentWindowAndOlderPage() = runTest {
        dbProvider.getActive().sessionMessageDao().upsertAll(
            (1L..5L).map { timeCreated ->
                com.openmate.core.database.entity.SessionMessageEntity(
                    id = "m$timeCreated",
                    sessionId = SESSION_ID,
                    type = "user",
                    data = "{\"text\":\"m$timeCreated\"}",
                    timeCreated = timeCreated,
                    timeUpdated = timeCreated,
                )
            },
        )

        val recent = repository.getRecentWindow(SESSION_ID, limit = 3)
        val older = repository.getOlderPage(
            sessionId = SESSION_ID,
            beforeTimeCreated = recent.first().timeCreated,
            beforeId = recent.first().id,
            limit = 2,
        )

        assertThat(recent.map { it.id }).containsExactly("m3", "m4", "m5").inOrder()
        assertThat(older.map { it.id }).containsExactly("m1", "m2").inOrder()
    }

    @Test
    fun incrementalSync_updatesExistingMessage() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"events":[],"maxSeq":1}
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [
                    {
                      "id": "assistant-1",
                      "sessionId": "session-1",
                      "type": "assistant",
                      "timeCreated": 1,
                      "timeUpdated": 1,
                      "data": {
                        "agent": "openmate",
                        "model": {},
                        "content": [],
                        "time": {
                          "created": 1
                        }
                      }
                    }
                  ],
                  "maxSeq": 1
                }
                """.trimIndent(),
            ),
        )
        repository.initSync(SESSION_ID, limit = 30)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [
                    {
                      "id": "assistant-1",
                      "sessionId": "session-1",
                      "type": "assistant",
                      "timeCreated": 1,
                      "timeUpdated": 2,
                      "data": {
                        "agent": "openmate",
                        "model": {},
                        "content": [{"type":"text","text":"updated text"}],
                        "time": {"created": 1, "completed": 2},
                        "finish": "stop"
                      }
                    }
                  ],
                  "deletedIds": [],
                  "hasMore": false,
                  "maxSeq": 2
                }
                """.trimIndent(),
            ),
        )

        repository.incrementalSync(SESSION_ID)

        val stored = dbProvider.getActive().sessionMessageDao().getById("assistant-1")!!
        assertThat(stored.data).contains("updated text")
        assertThat(stored.completedAt).isEqualTo(2L)
    }

    @Test
    fun incrementalSync_deletesMessagesWhenServerCountShrinks() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"events":[],"maxSeq":1}
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [
                    {
                      "id": "m1",
                      "sessionId": "session-1",
                      "type": "user",
                      "timeCreated": 1,
                      "timeUpdated": 1,
                      "data": {"text":"hello"}
                    },
                    {
                      "id": "m2",
                      "sessionId": "session-1",
                      "type": "assistant",
                      "timeCreated": 2,
                      "timeUpdated": 2,
                      "data": {"content":[],"time":{"created":2}}
                    }
                  ],
                  "maxSeq": 1
                }
                """.trimIndent(),
            ),
        )
        repository.initSync(SESSION_ID, limit = 30)

        assertThat(dbProvider.getActive().sessionMessageDao().getById("m2")).isNotNull()

        // Gate: server reports only 1 alive in range < local count 2.
        server.enqueue(
            MockResponse().setBody(
                """
                {"messages":[],"hasMore":false,"maxSeq":2,"serverCount":1}
                """.trimIndent(),
            ),
        )
        // Repair (n=2 <= 100): only m1 is alive on the server.
        server.enqueue(
            MockResponse().setBody(
                """
                {"ids":["m1"]}
                """.trimIndent(),
            ),
        )

        repository.incrementalSync(SESSION_ID)

        assertThat(dbProvider.getActive().sessionMessageDao().getById("m2")).isNull()
        assertThat(dbProvider.getActive().sessionMessageDao().getById("m1")).isNotNull()
    }

    @Test
    fun incrementalSync_usesProbeRepairForLargeSessions() = runTest {
        val dao = dbProvider.getActive().sessionMessageDao()
        dao.upsertAll(
            (0..104).map { i ->
                com.openmate.core.database.entity.SessionMessageEntity(
                    id = "m%03d".format(i),
                    sessionId = SESSION_ID,
                    type = "user",
                    data = "{\"text\":\"m$i\"}",
                    timeCreated = i.toLong(),
                    timeUpdated = i.toLong(),
                )
            },
        )
        dbProvider.getActive().syncStateDao().upsert(SyncStateEntity(SESSION_ID, 0L, 0L, 0L))

        // Gate: 102 alive < 105 local -> a 3-message suffix was deleted.
        server.enqueue(
            MockResponse().setBody(
                """{"messages":[],"hasMore":false,"maxSeq":2,"serverCount":102}""",
            ),
        )
        // Probe prefix counts at positions 0,11,...,99,104.
        server.enqueue(
            MockResponse().setBody(
                """{"counts":[1,12,23,34,45,56,67,78,89,100,102]}""",
            ),
        )
        // Alive ids inside the bracketed block [m099, m104].
        server.enqueue(
            MockResponse().setBody(
                """{"ids":["m099","m100","m101"]}""",
            ),
        )

        repository.incrementalSync(SESSION_ID)

        assertThat(dao.getById("m101")).isNotNull()
        assertThat(dao.getById("m102")).isNull()
        assertThat(dao.getById("m103")).isNull()
        assertThat(dao.getById("m104")).isNull()
    }

    @Test
    fun incrementalSync_logsPackageBytes() = runTest {
        val responseBody =
            """
            {
              "messages": [
                {
                  "id": "m5",
                  "sessionId": "session-1",
                  "type": "user",
                  "timeCreated": 5,
                  "timeUpdated": 5,
                  "data": {"text":"new prompt"}
                }
              ],
              "deletedIds": [],
              "hasMore": false,
              "maxSeq": 11
            }
            """.trimIndent()
        val expectedPackageBytes = responseBody.toByteArray(StandardCharsets.UTF_8).size

        server.enqueue(
            MockResponse().setBody(
                """
                {"events":[],"maxSeq":10}
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [],
                  "maxSeq": 10
                }
                """.trimIndent(),
            ),
        )
        repository.initSync(SESSION_ID, limit = 30)

        server.enqueue(MockResponse().setBody(responseBody))

        repository.incrementalSync(SESSION_ID)

        val rendered = logStore.entries.value.map { it.renderedText }
        assertThat(rendered.any { it.contains("增量包返回") && it.contains("bytes=$expectedPackageBytes") }).isTrue()
        assertThat(rendered.any { it.contains("增量同步结束") }).isTrue()
    }

    @Test
    fun incrementalSync_logsFailureWhenMessagesFetchFails() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"events":[],"maxSeq":10}
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "messages": [],
                  "maxSeq": 10
                }
                """.trimIndent(),
            ),
        )
        repository.initSync(SESSION_ID, limit = 30)

        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("bridge exploded"),
        )

        val result = runCatching {
            repository.incrementalSync(SESSION_ID)
        }

        assertThat(result.exceptionOrNull()).isNotNull()
        val rendered = logStore.entries.value.map { it.renderedText }
        assertThat(rendered.any { it.contains("增量同步失败") }).isTrue()
    }

    @Test
    fun getLastRoundDuration_longTurnUsesFullHistoryTurnInput() = runTest {
        val dao = dbProvider.getActive().sessionMessageDao()
        val messages = buildList {
            add(entity("prev-user", "user", 100_000L))
            add(entity("prev-assistant", "assistant", 100_100L, completedAt = 200_000L))
            add(entity("prev-idle", "idle", 200_100L))
            add(entity("cur-user", "user", 1_000_000L))
            for (i in 1..35) {
                val start = 1_000_000L + i * 1_000L
                add(entity("step-$i", "assistant", start, completedAt = start + 500L))
            }
            add(entity("final-assistant", "assistant", 2_190_000L, completedAt = 2_191_000L))
            add(entity("final-idle", "idle", 2_192_000L))
        }
        dao.upsertAll(messages)

        val duration = repository.getLastRoundDuration(SESSION_ID)

        assertThat(duration).isEqualTo(1_191_000L)
    }

    @Test
    fun getTurnStats_computesDurationAndSpeedFromTurnAssistantSteps() = runTest {
        val dao = dbProvider.getActive().sessionMessageDao()
        dao.upsertAll(
            listOf(
                entity("user", "user", 1_000L),
                entity(
                    "step-1",
                    "assistant",
                    1_100L,
                    completedAt = 1_500L,
                    data = """{"time":{"created":1100,"firstToken":1200,"streamed":1400},"tokens":{"output":100,"reasoning":20}}""",
                ),
                entity(
                    "final",
                    "assistant",
                    2_000L,
                    completedAt = 3_000L,
                    data = """{"time":{"created":2000,"firstToken":2100,"streamed":2400},"tokens":{"output":200,"reasoning":30}}""",
                ),
                entity("idle", "idle", 3_100L),
            ),
        )

        val stats = repository.getTurnStats(SESSION_ID, "final")

        assertThat(stats?.durationMs).isEqualTo(2_000L)
        assertThat(stats?.tokensPerSecond).isWithin(1e-9).of(700.0)
    }

    @Test
    fun getLastRoundDuration_wakeTurnAfterIdleStartsFromSyntheticNotice() = runTest {
        val dao = dbProvider.getActive().sessionMessageDao()
        dao.upsertAll(
            listOf(
                entity("user", "user", 1_000L),
                entity("assistant-1", "assistant", 1_100L, completedAt = 2_000L),
                entity("idle-1", "idle", 2_100L),
                entity("synthetic", "synthetic", 10_000L),
                entity("assistant-2", "assistant", 10_100L, completedAt = 12_000L),
                entity("idle-2", "idle", 12_100L),
            ),
        )

        val duration = repository.getLastRoundDuration(SESSION_ID)

        assertThat(duration).isEqualTo(2_000L)
    }

    private fun entity(
        id: String,
        type: String,
        timeCreated: Long,
        completedAt: Long? = null,
        data: String = "{}",
    ) = SessionMessageEntity(
        id = id,
        sessionId = SESSION_ID,
        type = type,
        data = data,
        timeCreated = timeCreated,
        timeUpdated = timeCreated,
        completedAt = completedAt,
        roundMark = true,
    )

    private companion object {
        const val PROFILE_ID = "profile-1"
        const val SESSION_ID = "session-1"
    }
}
