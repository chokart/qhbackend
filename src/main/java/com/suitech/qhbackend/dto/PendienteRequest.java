package com.suitech.qhbackend.dto;

import com.suitech.qhbackend.model.PendienteCriticidad;
import com.suitech.qhbackend.model.PendienteStatus;
import lombok.Data;

@Data
public class PendienteRequest {
    private String detalle;
    private String area;
    private PendienteStatus estado;
    private PendienteCriticidad criticidad;
    private Integer avance;
}
