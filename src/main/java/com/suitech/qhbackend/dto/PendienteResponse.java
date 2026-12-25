package com.suitech.qhbackend.dto;

import com.suitech.qhbackend.model.Pendiente;
import com.suitech.qhbackend.model.PendienteCriticidad;
import com.suitech.qhbackend.model.PendienteStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

@Data
@Builder
public class PendienteResponse {
    private Long id;
    private String detalle;
    private LocalDateTime fechaCreacion;
    private String area;
    private PendienteStatus estado;
    private PendienteCriticidad criticidad;
    private Integer avance;
    private String creadoPor;
    private String actualizadoPor;
    private LocalDateTime fechaActualizacion;
    private List<PendienteUpdateResponse> updates;

    public static PendienteResponse from(Pendiente p) {
        return PendienteResponse.builder()
                .id(p.getId())
                .detalle(p.getDetalle())
                .fechaCreacion(p.getFechaCreacion())
                .area(p.getArea())
                .estado(p.getEstado())
                .criticidad(p.getCriticidad() != null ? p.getCriticidad() : PendienteCriticidad.MEDIO)
                .avance(p.getAvance())
                .creadoPor(p.getCreadoPor())
                .actualizadoPor(p.getActualizadoPor())
                .fechaActualizacion(p.getFechaActualizacion())
                .updates(p.getUpdates() == null ? List.of() : p.getUpdates().stream()
                        .sorted(Comparator.comparing(u -> u.getFecha() == null ? LocalDateTime.MIN : u.getFecha()))
                        .map(PendienteUpdateResponse::from)
                        .toList())
                .build();
    }
}
