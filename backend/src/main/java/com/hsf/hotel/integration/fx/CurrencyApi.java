package com.hsf.hotel.integration.fx;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Map;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/currency")
public class CurrencyApi {

    private final ExchangeRateService exchangeRateService;

    public CurrencyApi(ExchangeRateService exchangeRateService) {
        this.exchangeRateService = exchangeRateService;
    }

    @GetMapping("/rates")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getRates() {
        var snap = exchangeRateService.getCurrentRates();
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "base", snap.base(),
                "rates", snap.rates(),
                "source", snap.source(),
                "updatedAt", snap.updatedAt().toString()
        )));
    }
}
