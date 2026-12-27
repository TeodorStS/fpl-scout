package ie.teodor.fplscout.api;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ie.teodor.fplscout.domain.Position;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** The read-only API. A wrong value is refused and never silently corrected. */
@RestController
@RequestMapping("/api/v1")
public class ScoutController {

    private final ScoutService service;

    public ScoutController(ScoutService service) {
        this.service = service;
    }

    /**
     * @param position     may be repeated; all positions when left out
     * @param maxPrice     in millions, so 7.5 means £7.5m
     * @param differential only players whom few managers own
     * @param maxOwnership what "few" means, in percent; only used with {@code differential}
     */
    @GetMapping("/scout")
    public ScoutResponse scout(
            @RequestParam(defaultValue = "") List<Position> position,
            @RequestParam(required = false) @DecimalMin("1") @DecimalMax("30") BigDecimal maxPrice,
            @RequestParam(defaultValue = "false") boolean differential,
            @RequestParam(defaultValue = "10") @DecimalMin("0") @DecimalMax("100") BigDecimal maxOwnership,
            @RequestParam(defaultValue = "false") boolean includeDoubtful,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
        return service.scout(new ScoutFilter(position, maxPrice, differential ? maxOwnership : null, includeDoubtful),
                limit);
    }

    @GetMapping("/players/{code}")
    public PlayerResponse player(@PathVariable int code) {
        return service.player(code);
    }

    @GetMapping("/meta")
    public MetaResponse meta() {
        return service.meta();
    }
}
