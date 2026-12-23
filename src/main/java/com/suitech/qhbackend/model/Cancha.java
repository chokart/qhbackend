package com.suitech.qhbackend.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cancha")
public class Cancha implements CanchaCycleTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;
    
    @Column(nullable = false, unique = true)
    private Integer number;
    
    private Double currentHeight; // Altura actual (max 1220)
    
    @Enumerated(EnumType.STRING)
    private CanchaStatus status;
    
    @Column(columnDefinition = "TEXT")
    private String comment;
    
    private String assignedEquipment;
    private String operatorName;
    
    private String lastUpdatedBy;
    private LocalDateTime updatedAt;

    // Pase de COMPACTADO -> POR_CICLONEAR: aprobación de Laboratorio y Geotecnia (o ADMIN)
    private Boolean labApproved;
    private String labApprovedBy;
    private LocalDateTime labApprovedAt;
    private Boolean geoApproved;
    private String geoApprovedBy;
    private LocalDateTime geoApprovedAt;

    @PrePersist
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
