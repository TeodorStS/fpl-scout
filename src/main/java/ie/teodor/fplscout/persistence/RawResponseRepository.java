package ie.teodor.fplscout.persistence;

import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RawResponseRepository extends MongoRepository<RawResponseDocument, String> {

    Optional<RawResponseDocument> findByEndpointAndFetchedOn(String endpoint, String fetchedOn);

    /** The newest copy. */
    Optional<RawResponseDocument> findFirstByEndpointOrderByFetchedOnDesc(String endpoint);

    /** The newest copy from before the given day. */
    Optional<RawResponseDocument> findFirstByEndpointAndFetchedOnLessThanOrderByFetchedOnDesc(
            String endpoint, String fetchedOn);
}
