package com.trybenode.rung.reputation;

import org.springframework.web.bind.annotation.*;

@RestController
public class ReputationController {
    private final ReputationService reputation;
    public ReputationController(ReputationService reputation) { this.reputation=reputation; }
    @GetMapping("/reputation/{address}") public ReputationPolicy.Result get(@PathVariable String address) { return reputation.evaluate(address); }
    @PostMapping("/admin/freelancers/{address}/recompute") public ReputationPolicy.Result recompute(@PathVariable String address) { return reputation.recompute(address); }
}
