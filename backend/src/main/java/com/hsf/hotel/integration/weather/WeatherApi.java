package com.hsf.hotel.integration.weather;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Map;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/weather")
public class WeatherApi {

    private final WeatherService weatherService;

    public WeatherApi(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    @GetMapping("/dalat")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDalatWeather() {
        return ResponseEntity.ok(ApiResponse.ok(weatherService.getDalatWeather()));
    }
}
