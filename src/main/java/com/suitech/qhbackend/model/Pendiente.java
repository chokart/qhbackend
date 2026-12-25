package com.suitech.qhbackend.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "pendiente")
public class Pendiente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String detalle;

    @Column(nullable = false)
    private LocalDateTime fechaCreacion;

    @Column(nullable = false)
    private String area;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private PendienteStatus estado = PendienteStatus.PENDIENTE;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(64) default 'MEDIO'")
    @Builder.Default
    private PendienteCriticidad criticidad = PendienteCriticidad.MEDIO;

    @Column(nullable = false)
    @Builder.Default
    private Integer avance = 0; // 0 a 100

    private String creadoPor;

    private String actualizadoPor;

    private LocalDateTime fechaActualizacion;

    @OneToMany(mappedBy = "pendiente", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("fecha ASC, id ASC")
    @Builder.Default
    private List<PendienteUpdate> updates = new ArrayList<>();
}
