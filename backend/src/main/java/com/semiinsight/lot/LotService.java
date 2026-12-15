package com.semiinsight.lot;

import java.util.List;

import org.springframework.stereotype.Service;

@Service
public class LotService {

    private final LotRepository repository;

    public LotService(LotRepository repository) {
        this.repository = repository;
    }

    public List<LotSummary> listLots() {
        return repository.findAllWithWafers();
    }
}
