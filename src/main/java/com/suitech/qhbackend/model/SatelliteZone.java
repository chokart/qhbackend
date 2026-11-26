package com.suitech.qhbackend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "satellite_zone")
public class SatelliteZone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "analysis_id", nullable = false)
    @JsonIgnore
    private SatelliteAnalysis analysis;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SatelliteZoneCategory category;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private String color;

    @Builder.Default
    private Boolean ndwiConfirmed = false;

    private Double areaPixels;
    private Double areaHectares;
    private Double percentage;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String coordinatesJson; // Array JSON de puntos [[y, x], ...] en CRS.Simple de Leaflet
}
