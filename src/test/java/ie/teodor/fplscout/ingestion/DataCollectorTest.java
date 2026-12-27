package ie.teodor.fplscout.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.persistence.IngestionRunDocument;
import ie.teodor.fplscout.persistence.IngestionRunDocument.Status;
import ie.teodor.fplscout.persistence.IngestionRunRepository;

@ExtendWith(OutputCaptureExtension.class)
class DataCollectorTest {

    private final IngestionRunRepository runs = mock();
    private final RawCopyCleaner rawCopies = mock();
    private final PlayerRemoval playerRemoval = mock();
    private final RawArchiveJob archive = mock();
    private final ReferenceSync referenceSync = mock();
    private final SnapshotRebuild snapshotRebuild = mock();
    private final MatchStatSync matchStatSync = mock();
    private final ScoutJob scoutJob = mock();
    private final RetentionJob retention = mock();
    private final AlertClient alerts = mock();

    @BeforeEach
    void everyJobSucceeds() {
        when(rawCopies.run()).thenReturn(JobResult.NOTHING_TO_DO);
        when(playerRemoval.run()).thenReturn(JobResult.NOTHING_TO_DO);
        when(archive.run()).thenReturn(JobResult.NOTHING_TO_DO);
        when(referenceSync.run()).thenReturn(JobResult.ok(Map.of("players", 5)));
        when(snapshotRebuild.run()).thenReturn(JobResult.NOTHING_TO_DO);
        when(matchStatSync.run()).thenReturn(JobResult.NOTHING_TO_DO);
        when(scoutJob.finalList()).thenReturn(JobResult.NOTHING_TO_DO);
        when(scoutJob.earlyList()).thenReturn(JobResult.NOTHING_TO_DO);
        when(retention.run()).thenReturn(JobResult.NOTHING_TO_DO);
    }

    @Test
    void beforeNineItOnlySyncs() {
        collectorAt("2026-11-12T08:59:59Z").collect();

        verify(archive, never()).run();
        verify(referenceSync).run();
        verify(matchStatSync).run();
    }

    @Test
    void fromNineItArchivesAndThenSyncs() {
        collectorAt("2026-11-12T09:00:00Z").collect();

        InOrder order = inOrder(playerRemoval, archive, referenceSync, snapshotRebuild, matchStatSync, scoutJob);
        order.verify(playerRemoval).run();
        order.verify(archive).run();
        order.verify(referenceSync).run();
        order.verify(snapshotRebuild).run();
        order.verify(matchStatSync).run();
        order.verify(scoutJob).finalList();
        order.verify(scoutJob).earlyList();
    }

    @Test
    void aFailedArchiveDoesNotStopTheSyncOrTheApp() {
        doThrow(new IllegalStateException()).when(archive).run();

        assertThatCode(() -> collectorAt("2026-11-12T10:00:00Z").collect()).doesNotThrowAnyException();

        verify(referenceSync).run();
    }

    @Test
    void aFailedSyncIsLoggedButOnlyWithAMessageKnownToBeSafe(CapturedOutput output) {
        doThrow(new ReferenceDataException("player 7 has unknown team id 99"))
                .doThrow(new IllegalStateException("Knee injury"))
                .when(referenceSync).run();
        DataCollector collector = collectorAt("2026-11-12T10:00:00Z");

        collector.collect();
        collector.collect();

        assertThat(output).contains("player 7 has unknown team id 99", "IllegalStateException")
                .doesNotContain("Knee");
    }

    @Test
    void anFplFailureDuringMatchStatsIsLoggedWithItsReason(CapturedOutput output) {
        doThrow(new FplClientException("event/17/live failed: HTTP 404")).when(matchStatSync).run();

        assertThatCode(() -> collectorAt("2026-11-12T10:00:00Z").collect()).doesNotThrowAnyException();

        assertThat(output).contains("Match stats failed: event/17/live failed: HTTP 404");
    }

    @Test
    void oneGoodReportADayOnceTheDailyCopiesAreStored() {
        DataCollector collector = collectorAt("2026-11-12T10:00:00Z");

        collector.collect();
        collector.collect();

        verify(alerts, times(1)).ok();
        verify(alerts, never()).fail(anyString());
    }

    @Test
    void noGoodReportBeforeNineOrWithoutTheDailyCopies() {
        collectorAt("2026-11-12T08:00:00Z").collect();
        when(archive.run()).thenReturn(new JobResult(Map.of(), "not archived: fixtures"));
        collectorAt("2026-11-12T10:00:00Z").collect();

        verifyNoInteractions(alerts);
    }

    @Test
    void aGameweekWithoutASnapshotRaisesAnAlert() {
        when(snapshotRebuild.run()).thenReturn(new JobResult(Map.of(), "no snapshot of gameweek [18]"));

        collectorAt("2026-11-12T10:00:00Z").collect();

        verify(alerts).fail("A gameweek has no snapshot");
        verify(alerts, never()).ok();
    }

    @Test
    void aLateFinalListRaisesAnAlert() {
        when(scoutJob.finalList()).thenReturn(new JobResult(Map.of("players", 5), "late final list of gameweek 18"));

        collectorAt("2026-11-12T10:00:00Z").collect();

        verify(alerts).fail("A final list is late or missing");
        verify(scoutJob).earlyList();
    }

    @Test
    void onlyRunsThatDidSomethingAreWrittenDown() {
        doThrow(new FplClientException("event/17/live failed: HTTP 404")).when(matchStatSync).run();

        collectorAt("2026-11-12T10:00:00Z").collect();

        ArgumentCaptor<IngestionRunDocument> captor = ArgumentCaptor.forClass(IngestionRunDocument.class);
        verify(runs, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(IngestionRunDocument::job, IngestionRunDocument::status, IngestionRunDocument::error)
                .containsExactly(tuple("Reference sync", Status.OK, null),
                        tuple("Match stats", Status.FAILED, "event/17/live failed: HTTP 404"));
    }

    @Test
    void twoRunsNeverOverlap() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        doAnswer(call -> {
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(100);
            running.decrementAndGet();
            return JobResult.NOTHING_TO_DO;
        }).when(archive).run();
        DataCollector collector = collectorAt("2026-11-12T10:00:00Z");

        CompletableFuture.allOf(CompletableFuture.runAsync(collector::collect),
                CompletableFuture.runAsync(collector::collect)).get(10, TimeUnit.SECONDS);

        assertThat(most).hasValue(1);
    }

    @Test
    void theScheduleIsHourlyFromNineToTheEndOfTheUtcDay() throws Exception {
        Scheduled scheduled = DataCollector.class.getMethod("collect").getAnnotation(Scheduled.class);
        CronExpression cron = CronExpression.parse(scheduled.cron());

        assertThat(scheduled.zone()).isEqualTo("UTC");
        assertThat(cron.next(LocalDateTime.parse("2026-11-12T00:00:00"))).isEqualTo("2026-11-12T09:00:00");
        assertThat(cron.next(LocalDateTime.parse("2026-11-12T09:00:00"))).isEqualTo("2026-11-12T10:00:00");
        assertThat(cron.next(LocalDateTime.parse("2026-11-12T23:00:00"))).isEqualTo("2026-11-13T09:00:00");
    }

    private DataCollector collectorAt(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        return new DataCollector(new JobRunner(runs, clock), rawCopies, playerRemoval, archive, referenceSync, snapshotRebuild,
                matchStatSync, scoutJob, retention, alerts, clock);
    }
}
