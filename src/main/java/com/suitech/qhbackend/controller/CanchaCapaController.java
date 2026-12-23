package com.suitech.qhbackend.controller;

import com.suitech.qhbackend.model.CanchaCapa;
import com.suitech.qhbackend.repository.CanchaCapaRepository;
import com.suitech.qhbackend.service.CanchaWorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/canchas-capas")
@RequiredArgsConstructor
public class CanchaCapaController {

    private final CanchaCapaRepository repository;
    private final CanchaWorkflowService workflowService;

    @GetMapping
    public List<CanchaCapa> getAllCanchasCapas() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(CanchaCapa::getNumber))
                .collect(Collectors.toList());
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateCanchaCapa(
            @PathVariable Integer id,
            @RequestBody CanchaCapa request,
            Authentication auth
    ) {
        CanchaCapa cancha = repository.findById(id).orElseThrow();

        try {
            if (request.getStatus() != null) {
                workflowService.applyStatusTransition(cancha, request.getStatus(), auth);
            }
        } catch (CanchaWorkflowService.WorkflowException e) {
            HttpStatus status = e.isForbidden() ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status).body(Map.of("message", e.getMessage()));
        }

        if (request.getCurrentCapa() != null) cancha.setCurrentCapa(request.getCurrentCapa());
        if (request.getComment() != null) cancha.setComment(request.getComment());
        if (request.getAssignedEquipment() != null) cancha.setAssignedEquipment(request.getAssignedEquipment());
        if (request.getOperatorName() != null) cancha.setOperatorName(request.getOperatorName());

        cancha.setLastUpdatedBy(auth != null ? auth.getName() : "SISTEMA");
        return ResponseEntity.ok(repository.save(cancha));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approveCanchaCapa(
            @PathVariable Integer id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth
    ) {
        CanchaCapa cancha = repository.findById(id).orElseThrow();
        try {
            String area = body != null ? body.get("area") : null;
            boolean promoted = workflowService.applyApproval(cancha, area, auth);
            CanchaCapa saved = repository.save(cancha);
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
}
