package com.suitech.qhbackend.dto;

import com.suitech.qhbackend.model.PendienteUpdate;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class PendienteUpdateResponse {
    private Long id;
    private String comentario;
    private String usuario;
    private LocalDateTime fecha;
    private Integer avance;

    public static PendienteUpdateResponse from(PendienteUpdate u) {
        return PendienteUpdateResponse.builder()
                .id(u.getId())
                .comentario(u.getComentario())
                .usuario(u.getUsuario())
                .fecha(u.getFecha())
                .avance(u.getAvance())
                .build();
    }
}
