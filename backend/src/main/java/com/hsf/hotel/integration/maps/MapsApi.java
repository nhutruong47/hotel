package com.hsf.hotel.integration.maps;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/maps")
public class MapsApi {

    private final MapsNearbyService mapsNearbyService;

    public MapsApi(MapsNearbyService mapsNearbyService) {
        this.mapsNearbyService = mapsNearbyService;
    }

    @GetMapping("/villas/{roomId}/nearby")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getNearby(@PathVariable Integer roomId) {
        return ResponseEntity.ok(ApiResponse.ok(mapsNearbyService.getNearbyLandmarks(roomId)));
    }
}
