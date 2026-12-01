package com.trybenode.rung.stellar;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/event-index")
public class EventIndexController {
    private final ContractEventIndex index;
    public EventIndexController(ContractEventIndex index) { this.index=index; }
    @GetMapping public ContractEventIndex.Status status() { return index.status(); }
    @PostMapping("/sync") public ContractEventIndex.Status sync() { return index.sync(); }
}
