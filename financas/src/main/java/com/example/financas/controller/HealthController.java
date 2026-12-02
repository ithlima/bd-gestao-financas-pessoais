package com.example.financas.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "Sistema")
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

  @Operation(
      summary = "Verifica a saúde da API",
      description =
          "Endpoint público de verificação de disponibilidade (healthcheck) para monitoramento e hospedagem.")
  @GetMapping
  public ResponseEntity<Map<String, String>> health() {
    return ResponseEntity.ok(Map.of("status", "UP"));
  }
}
