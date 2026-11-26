package com.suitech.qhbackend.repository;

import com.suitech.qhbackend.model.SatelliteAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface SatelliteAnalysisRepository extends JpaRepository<SatelliteAnalysis, Long> {

    interface SummaryView {
        Long getId();
        String getTitle();
        LocalDate getCaptureDate();
        String getFilterType();
        String getStatus();
        Integer getImageWidth();
        Integer getImageHeight();
        Double getMetersPerPixel();
        String getSummaryText();
        String getCreatedBy();
        LocalDateTime getCreatedAt();
        Boolean getHasNdwiImage();
    }

    @Query("""
            SELECT a.id AS id,
                   a.title AS title,
                   a.captureDate AS captureDate,
                   a.filterType AS filterType,
                   a.status AS status,
                   a.imageWidth AS imageWidth,
                   a.imageHeight AS imageHeight,
                   a.metersPerPixel AS metersPerPixel,
                   a.summaryText AS summaryText,
                   a.createdBy AS createdBy,
                   a.createdAt AS createdAt,
                   CASE WHEN a.ndwiImageData IS NOT NULL THEN true ELSE false END AS hasNdwiImage
            FROM SatelliteAnalysis a
            ORDER BY a.createdAt DESC
            """)
    List<SummaryView> findAllSummaries();
}
