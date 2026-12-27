package ie.teodor.fplscout.persistence;

import java.time.Instant;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface IngestionRunRepository extends MongoRepository<IngestionRunDocument, String> {

    /** Returns how many were deleted. */
    int deleteByStartedAtBefore(Instant cutoff);
}
