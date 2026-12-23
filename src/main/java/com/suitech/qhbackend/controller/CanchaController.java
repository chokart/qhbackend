package com.suitech.qhbackend.controller;

import com.suitech.qhbackend.model.Cancha;
import com.suitech.qhbackend.repository.CanchaRepository;
import com.suitech.qhbackend.service.CanchaWorkflowService;
import com.suitech.qhbackend.service.GeotecniaReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/canchas")
@RequiredArgsConstructor
public class CanchaController {

    private final CanchaRepository repository;
    private final GeotecniaReportService reportService;
    private final CanchaWorkflowService workflowService;

    @GetMapping
    public List<Cancha> getAllCanchas() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(Cancha::getNumber))
                .collect(Collectors.toList());
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateCancha(
            @PathVariable Integer id,
            @RequestBody Cancha request,
            Authentication auth
    ) {
        Cancha cancha = repository.findById(id).orElseThrow();

        try {
            if (request.getStatus() != null) {
                workflowService.applyStatusTransition(cancha, request.getStatus(), auth);
            }
        } catch (CanchaWorkflowService.WorkflowException e) {
            HttpStatus status = e.isForbidden() ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status).body(Map.of("message", e.getMessage()));
        }

        if (request.getCurrentHeight() != null) cancha.setCurrentHeight(request.getCurrentHeight());
        if (request.getComment() != null) cancha.setComment(request.getComment());
        if (request.getAssignedEquipment() != null) cancha.setAssignedEquipment(request.getAssignedEquipment());
        if (request.getOperatorName() != null) cancha.setOperatorName(request.getOperatorName());

        cancha.setLastUpdatedBy(auth != null ? auth.getName() : "SISTEMA");
        return ResponseEntity.ok(repository.save(cancha));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approveCancha(
            @PathVariable Integer id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth
    ) {
        Cancha cancha = repository.findById(id).orElseThrow();
        try {
            String area = body != null ? body.get("area") : null;
            boolean promoted = workflowService.applyApproval(cancha, area, auth);
            Cancha saved = repository.save(cancha);
            return ResponseEntity.ok(Map.of(
                    "cancha", saved,
                    "promoted", promoted,
                    "message", promoted
                            ? "Pase completado: la cancha pasó a POR CICLONEAR."
                            : "Aprobación registrada. Falta la aprobación de la otra área para pasar a POR CICLONEAR."
            ));
        } catch (CanchaWorkflowService.WorkflowException e) {
            HttpStatus status = e.isForbidden() ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping(value = "/upload-perfil", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadPerfilPdf(
            @RequestParam("file") MultipartFile file,
            Authentication auth
    ) {
        try {
            String username = auth != null ? auth.getName() : "ADMIN";
            GeotecniaReportService.ImportReportResult result = reportService.processPerfilPdf(file, username);
            return ResponseEntity.ok(result);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body("Error procesando el perfil PDF: " + e.getMessage());
        }
    }

    @PostMapping(value = "/upload-canchas", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadCanchasPdf(
            @RequestParam("file") MultipartFile file,
            Authentication auth
    ) {
        try {
            String username = auth != null ? auth.getName() : "ADMIN";
            GeotecniaReportService.ImportReportResult result = reportService.processCanchasPdf(file, username);
            return ResponseEntity.ok(result);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body("Error procesando el reporte de canchas PDF: " + e.getMessage());
        }
    }

    @PostMapping(value = "/import-report", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importGeotecniaReport(
            @RequestParam("file") MultipartFile file,
            Authentication auth
    ) {
        try {
            String username = auth != null ? auth.getName() : "ADMIN";
            String filename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
            if (filename.contains("perfil")) {
                return ResponseEntity.ok(reportService.processPerfilPdf(file, username));
            } else {
                return ResponseEntity.ok(reportService.processCanchasPdf(file, username));
            }
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body("Error procesando el reporte PDF: " + e.getMessage());
        }
    }
}
