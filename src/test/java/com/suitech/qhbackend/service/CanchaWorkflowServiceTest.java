package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.Cancha;
import com.suitech.qhbackend.model.CanchaStatus;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CanchaWorkflowServiceTest {

    private final CanchaWorkflowService service = new CanchaWorkflowService();

    private Authentication auth(String user, String role) {
        return new UsernamePasswordAuthenticationToken(
                user, "pwd", List.of(new SimpleGrantedAuthority(role))
        );
    }

    @Test
    void testFullCycleAndLabGeoApprovalFlow() {
        Cancha cancha = Cancha.builder().number(1).status(CanchaStatus.POR_CICLONEAR).build();
        Authentication op = auth("op1", "OPERACIONES");
        Authentication lab = auth("lab1", "LABORATORIO");
        Authentication geo = auth("geo1", "GEOTECNIA");

        // Avance secuencial permitido
        service.applyStatusTransition(cancha, CanchaStatus.CICLONEANDO, op);
        service.applyStatusTransition(cancha, CanchaStatus.DRENANDO, op);
        service.applyStatusTransition(cancha, CanchaStatus.POR_PREPARAR_BERMA, op);
        service.applyStatusTransition(cancha, CanchaStatus.POR_COMPACTAR, op);
        service.applyStatusTransition(cancha, CanchaStatus.COMPACTADO, op);
        assertEquals(CanchaStatus.COMPACTADO, cancha.getStatus());

        // No puede volver a POR_CICLONEAR manualmente sin aprobaciones
        assertThrows(CanchaWorkflowService.WorkflowException.class,
                () -> service.applyStatusTransition(cancha, CanchaStatus.POR_CICLONEAR, op));

        // OPERACIONES no puede aprobar
        CanchaWorkflowService.WorkflowException ex = assertThrows(CanchaWorkflowService.WorkflowException.class,
                () -> service.applyApproval(cancha, null, op));
        assertTrue(ex.isForbidden());

        // LABORATORIO aprueba primero: aún sigue en COMPACTADO
        boolean promotedAfterLab = service.applyApproval(cancha, null, lab);
        assertFalse(promotedAfterLab);
        assertTrue(Boolean.TRUE.equals(cancha.getLabApproved()));
        assertFalse(Boolean.TRUE.equals(cancha.getGeoApproved()));
        assertEquals(CanchaStatus.COMPACTADO, cancha.getStatus());

        // GEOTECNIA aprueba segundo: pasa automáticamente a POR_CICLONEAR y reinicia aprobaciones
        boolean promotedAfterGeo = service.applyApproval(cancha, null, geo);
        assertTrue(promotedAfterGeo);
        assertEquals(CanchaStatus.POR_CICLONEAR, cancha.getStatus());
        assertFalse(Boolean.TRUE.equals(cancha.getLabApproved()));
        assertFalse(Boolean.TRUE.equals(cancha.getGeoApproved()));
    }

    @Test
    void testSkipStepRejectedForOperatorButAdminCanApproveFull() {
        Cancha cancha = Cancha.builder().number(2).status(CanchaStatus.POR_CICLONEAR).build();
        Authentication op = auth("op1", "OPERACIONES");
        Authentication admin = auth("admin", "ADMIN");

        assertThrows(CanchaWorkflowService.WorkflowException.class,
                () -> service.applyStatusTransition(cancha, CanchaStatus.DRENANDO, op));

        // Excepciones permitidas en cualquier momento
        service.applyStatusTransition(cancha, CanchaStatus.STAND_BY, op);
        assertEquals(CanchaStatus.STAND_BY, cancha.getStatus());

        // Admin puede poner COMPACTADO y dar pase completo
        service.applyStatusTransition(cancha, CanchaStatus.COMPACTADO, admin);
        boolean promoted = service.applyApproval(cancha, "ADMIN", admin);
        assertTrue(promoted);
        assertEquals(CanchaStatus.POR_CICLONEAR, cancha.getStatus());
    }
}
