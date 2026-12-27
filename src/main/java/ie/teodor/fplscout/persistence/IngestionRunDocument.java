package ie.teodor.fplscout.persistence;

import java.time.Instant;
import java.util.Map;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/** @param error what went wrong; null for a run without problems */
@Document("ingestion_runs")
@CompoundIndex(name = "job_startedAt", def = "{'job': 1, 'startedAt': 1}")
public record IngestionRunDocument(@Id String id, String job, Instant startedAt, Instant finishedAt, Status status,
        Map<String, Integer> counts, String error) {

    public enum Status { OK, FAILED }
}
