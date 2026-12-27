package ie.teodor.fplscout.ingestion;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.RawResponseRepository.CopyName;

/**
 * Cleans stored raw copies again when the list of banned fields has grown since they were stored. Each copy
 * remembers which list it was cleaned with, so this happens once, and again after an old backup is restored.
 */
@Component
public class RawCopyCleaner {

    private final RawResponseRepository rawResponses;
    private final RawBodySanitiser sanitiser;

    public RawCopyCleaner(RawResponseRepository rawResponses, RawBodySanitiser sanitiser) {
        this.rawResponses = rawResponses;
        this.sanitiser = sanitiser;
    }

    public JobResult run() {
        List<CopyName> outdated = rawResponses.findByCleanedWithNot(RawResponseDocument.CLEANING_RULES);
        // One at a time, because a body is large.
        outdated.forEach(name -> rawResponses.findById(name.getId())
                .ifPresent(copy -> rawResponses.save(copy.cleanedAgain(sanitiser.sanitise(copy.body())))));
        return outdated.isEmpty() ? JobResult.NOTHING_TO_DO
                : JobResult.ok(Map.of("rawCopiesCleanedAgain", outdated.size()));
    }
}
