package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.CanchaCycleTarget;
import com.suitech.qhbackend.model.CanchaStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Reglas del ciclo de trabajo de una cancha:
 * POR_CICLONEAR -> CICLONEANDO -> DRENANDO -> POR_PREPARAR_BERMA -> POR_COMPACTAR -> COMPACTADO
 * -> (aprobación de Laboratorio y Geotecnia, o ADMIN) -> POR_CICLONEAR.
 *
 * STAND_BY y OBSERVADA son estados de pausa/observación que pueden usarse en cualquier momento.
 */
@Service
public class CanchaWorkflowService {

    public static final List<CanchaStatus> CYCLE = List.of(
            CanchaStatus.POR_CICLONEAR,
            CanchaStatus.CICLONEANDO,
            CanchaStatus.DRENANDO,
            CanchaStatus.POR_PREPARAR_BERMA,
            CanchaStatus.POR_COMPACTAR,
            CanchaStatus.COMPACTADO
    );

    public static final List<CanchaStatus> EXCEPTIONS = List.of(
            CanchaStatus.STAND_BY,
            CanchaStatus.OBSERVADA
    );

    public static final List<String> APPROVER_ROLES = List.of("ADMIN", "LABORATORIO", "GEOTECNIA");

    public static class WorkflowException extends RuntimeException {
        private final boolean forbidden;

        public WorkflowException(String message) {
            this(message, false);
        }

        public WorkflowException(String message, boolean forbidden) {
            super(message);
            this.forbidden = forbidden;
        }

        public boolean isForbidden() {
            return forbidden;
        }
    }

    public static boolean isException(CanchaStatus status) {
        return status != null && EXCEPTIONS.contains(status);
    }

    public static CanchaStatus nextStatus(CanchaStatus current) {
        int idx = CYCLE.indexOf(current);
        if (idx < 0 || idx >= CYCLE.size() - 1) return null;
        return CYCLE.get(idx + 1);
    }

    public static String label(CanchaStatus status) {
        return status != null ? status.name().replace('_', ' ') : "sin estado";
    }

    public String resolveRole(Authentication auth) {
        if (auth == null || auth.getAuthorities() == null) return "USER";
        return auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a != null && !a.isBlank())
                .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                .findFirst()
                .orElse("USER")
                .toUpperCase(Locale.ROOT);
    }

    /**
     * Valida un cambio manual de estado. Lanza WorkflowException si no está permitido.
     */
    public void validateTransition(CanchaStatus current, CanchaStatus requested,
                                   boolean labApproved, boolean geoApproved, String role) {
        if (requested == null) {
            throw new WorkflowException("El estado es obligatorio.");
        }
        if (requested == current) return;
        if ("ADMIN".equals(role)) return;
        if (current == null) return;

        if (requested == CanchaStatus.POR_CICLONEAR) {
            if (!(labApproved && geoApproved)) {
                throw new WorkflowException("Para volver a POR CICLONEAR se requiere la aprobación de Laboratorio y de Geotecnia.");
            }
            return;
        }

        if (isException(requested)) return;

        if (isException(current)) {
            // Desde una pausa/observación se puede reanudar en cualquier paso del ciclo.
            // El retorno a POR_CICLONEAR ya pasó por la validación de aprobaciones.
            return;
        }

        if (current == CanchaStatus.COMPACTADO) {
            throw new WorkflowException("La cancha está COMPACTADA: requiere aprobación de Laboratorio y Geotecnia para volver a POR CICLONEAR (solo puede marcarse STAND BY u OBSERVADA).");
        }

        CanchaStatus next = nextStatus(current);
        if (next == requested) return;

        throw new WorkflowException(String.format(
                "Transición no permitida: de %s solo se puede avanzar a %s (o marcar STAND BY / OBSERVADA).",
                label(current), next != null ? label(next) : "—"));
    }

    /**
     * Resuelve y valida el área de aprobación para el rol autenticado.
     * LABORATORIO solo puede aprobar LABORATORIO; GEOTECNIA solo GEOTECNIA; ADMIN puede aprobar cualquier área
     * o dar el pase final completo (ADMIN).
     */
    public String resolveApprovalArea(String role, String requestedArea) {
        if (!APPROVER_ROLES.contains(role)) {
            throw new WorkflowException("Solo usuarios de Laboratorio, Geotecnia o ADMIN pueden dar el pase a POR CICLONEAR.", true);
        }
        String area = requestedArea == null ? "" : requestedArea.trim().toUpperCase(Locale.ROOT);
        if (area.isEmpty()) area = "ADMIN".equals(role) ? "ADMIN" : role;
        if (!area.equals("ADMIN") && !area.equals("LABORATORIO") && !area.equals("GEOTECNIA")) {
            throw new WorkflowException("Área de aprobación inválida: " + area + ". Use LABORATORIO o GEOTECNIA.");
        }
        if (!"ADMIN".equals(role) && !area.equals(role)) {
            throw new WorkflowException("Tu rol " + role + " no puede dar la aprobación de " + area + ".", true);
        }
        return area;
    }

    public void validateCanApprove(CanchaStatus current) {
        if (current != CanchaStatus.COMPACTADO) {
            throw new WorkflowException(String.format(
                    "Solo se puede dar el pase cuando la cancha está COMPACTADA (estado actual: %s).",
                    label(current)));
        }
    }

    public void resetApprovals(CanchaCycleTarget target) {
        target.setLabApproved(false);
        target.setLabApprovedBy(null);
        target.setLabApprovedAt(null);
        target.setGeoApproved(false);
        target.setGeoApprovedBy(null);
        target.setGeoApprovedAt(null);
    }

    /**
     * Valida y aplica un cambio de estado manual en una Cancha o CanchaCapa.
     */
    public void applyStatusTransition(CanchaCycleTarget target, CanchaStatus requestedStatus, Authentication auth) {
        CanchaStatus current = target.getStatus();
        if (requestedStatus == null || requestedStatus == current) {
            return;
        }
        String role = resolveRole(auth);
        boolean labOk = Boolean.TRUE.equals(target.getLabApproved());
        boolean geoOk = Boolean.TRUE.equals(target.getGeoApproved());
        validateTransition(current, requestedStatus, labOk, geoOk, role);
        target.setStatus(requestedStatus);
        resetApprovals(target);
    }

    /**
     * Aplica la aprobación de Laboratorio, Geotecnia o ADMIN sobre una cancha COMPACTADA.
     * Si ambas áreas quedan aprobadas, pasa automáticamente a POR_CICLONEAR y reinicia las aprobaciones.
     */
    public boolean applyApproval(CanchaCycleTarget target, String requestedArea, Authentication auth) {
        String role = resolveRole(auth);
        String username = auth != null ? auth.getName() : "SISTEMA";
        validateCanApprove(target.getStatus());
        String area = resolveApprovalArea(role, requestedArea);
        LocalDateTime now = LocalDateTime.now();

        if ("LABORATORIO".equals(area) || "ADMIN".equals(area)) {
            target.setLabApproved(true);
            target.setLabApprovedBy(username);
            target.setLabApprovedAt(now);
        }
        if ("GEOTECNIA".equals(area) || "ADMIN".equals(area)) {
            target.setGeoApproved(true);
            target.setGeoApprovedBy(username);
            target.setGeoApprovedAt(now);
        }

        target.setLastUpdatedBy(username);

        boolean bothApproved = Boolean.TRUE.equals(target.getLabApproved())
                && Boolean.TRUE.equals(target.getGeoApproved());

        if (bothApproved) {
            target.setStatus(CanchaStatus.POR_CICLONEAR);
            resetApprovals(target);
            return true;
        }
        return false;
    }
}
