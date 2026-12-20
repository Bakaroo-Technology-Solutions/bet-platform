package com.sunsetbet.platform.api;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PlatformController {
    @GetMapping("/status")
    Map<String, String> status() {
        return Map.of("service", "sunset-bet", "mode", "scaffold", "realMoneyEnabled", "false");
    }
}
