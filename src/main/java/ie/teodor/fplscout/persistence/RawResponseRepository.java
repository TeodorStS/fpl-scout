package ie.teodor.fplscout.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RawResponseRepository extends MongoRepository<RawResponseDocument, String> {

    Optional<RawResponseDocument> findByEndpointAndFetchedOn(String endpoint, String fetchedOn);

    /** The newest copy from before the given moment. */
    Optional<RawResponseDocument> findFirstByEndpointInAndFetchedAtLessThanOrderByFetchedAtDesc(
            List<String> endpoints, Instant before);

    /** The copies fetched between the two moments, newest first. */
    List<RawResponseDocument> findByEndpointInAndFetchedAtBetweenOrderByFetchedAtDesc(
            List<String> endpoints, Instant after, Instant before);

    /** All copies, oldest first, without their bodies. */
    List<CopyName> findAllByOrderByFetchedAtAsc();

    /** The copies that were cleaned with other rules, or before the rules had a number. Without their bodies. */
    List<CopyName> findByCleanedWithNot(int rules);

    /** Returns how many were deleted. */
    int deleteByFetchedAtBefore(Instant cutoff);

    interface CopyName {

        String getId();

        String getEndpoint();
    }
}
