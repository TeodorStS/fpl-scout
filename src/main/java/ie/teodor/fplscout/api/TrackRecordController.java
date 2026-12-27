package ie.teodor.fplscout.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Shows how good the model has been so far. */
@RestController
@RequestMapping("/api/v1")
public class TrackRecordController {

    private final TrackRecordService service;

    public TrackRecordController(TrackRecordService service) {
        this.service = service;
    }

    @GetMapping("/scout/runs")
    public RunListResponse runs() {
        return service.runs();
    }

    @GetMapping("/scout/runs/{gameweek}")
    public RunResponse run(@PathVariable int gameweek) {
        return service.run(gameweek);
    }

    @GetMapping("/backtest/summary")
    public BacktestResponse backtest() {
        return service.backtest();
    }
}
