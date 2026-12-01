package com.trybenode.rung.job;

import com.trybenode.rung.stellar.ContractEvents;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/jobs/events")
public class ContractEventsController {
    private final ContractEvents events;
    public ContractEventsController(ContractEvents events) { this.events=events; }
    @GetMapping public ContractEvents.Page list(@RequestParam(required=false) Long startLedger,@RequestParam(required=false) String cursor) {
        return events.list(startLedger,cursor);
    }
}
