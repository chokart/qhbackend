package com.suitech.qhbackend.dto;

import com.suitech.qhbackend.model.PendienteStatus;
import lombok.Data;

@Data
public class PendienteUpdateRequest {
    private String comentario;
    private Integer avance;
    private PendienteStatus estado;
}
