package com.suitech.qhbackend.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "satellite_analysis")
public class SatelliteAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    private LocalDate captureDate;

    @Column(nullable = false)
    @Builder.Default
    private String filterType = "SWIR";

    @Column(nullable = false)
    @Builder.Default
    private String status = "PENDIENTE"; // PENDIENTE | ANALIZADO

    @Column(columnDefinition = "BYTEA", nullable = false)
    private byte[] imageData;

    private String imageContentType;
    private Integer imageWidth;
    private Integer imageHeight;

    @Column(columnDefinition = "BYTEA")
    private byte[] ndwiImageData;

    private String ndwiContentType;

    // Escala aproximada para calcular hectáreas (metros por píxel en la imagen original)
    @Builder.Default
    private Double metersPerPixel = 2.5;

    @Column(columnDefinition = "TEXT")
    private String summaryText;

    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "analysis", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<SatelliteZone> zones = new ArrayList<>();

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
