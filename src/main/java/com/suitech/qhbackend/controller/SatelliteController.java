package com.suitech.qhbackend.controller;

import com.suitech.qhbackend.model.SatelliteAnalysis;
import com.suitech.qhbackend.model.SatelliteZone;
import com.suitech.qhbackend.repository.SatelliteAnalysisRepository;
import com.suitech.qhbackend.repository.SatelliteZoneRepository;
import com.suitech.qhbackend.service.SatelliteImageAnalyzerService;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/satellite")
@RequiredArgsConstructor
public class SatelliteController {

    private final SatelliteAnalysisRepository analysisRepository;
    private final SatelliteZoneRepository zoneRepository;
    private final SatelliteImageAnalyzerService analyzerService;

    @GetMapping
    public List<SatelliteAnalysisRepository.SummaryView> listAnalyses() {
        return analysisRepository.findAllSummaries();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<AnalysisDetailDto> getAnalysis(@PathVariable Long id) {
        SatelliteAnalysis analysis = analysisRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Análisis no encontrado: " + id));
        List<SatelliteZone> zones = zoneRepository.findByAnalysisIdOrderByAreaHectaresDesc(id);
        return ResponseEntity.ok(toDetailDto(analysis, zones));
    }

    @GetMapping("/{id}/image")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> getMainImage(@PathVariable Long id) {
        SatelliteAnalysis analysis = analysisRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Análisis no encontrado: " + id));
        MediaType mediaType = parseMediaType(analysis.getImageContentType());
        return ResponseEntity.ok()
                .contentType(mediaType)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS))
                .body(analysis.getImageData());
    }

    @GetMapping("/{id}/ndwi-image")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> getNdwiImage(@PathVariable Long id) {
        SatelliteAnalysis analysis = analysisRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Análisis no encontrado: " + id));
        if (analysis.getNdwiImageData() == null) {
            return ResponseEntity.notFound().build();
        }
        MediaType mediaType = parseMediaType(analysis.getNdwiContentType());
        return ResponseEntity.ok()
                .contentType(mediaType)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS))
                .body(analysis.getNdwiImageData());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadAnalysis(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "ndwiFile", required = false) MultipartFile ndwiFile,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "captureDate", required = false) String captureDateStr,
            @RequestParam(value = "filterType", defaultValue = "SWIR") String filterType,
            @RequestParam(value = "metersPerPixel", defaultValue = "2.5") Double metersPerPixel,
            Authentication auth
    ) {
        try {
            if (file == null || file.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Debes seleccionar una imagen satelital (JPG, PNG o TIFF)."));
            }

            byte[] imageBytes = file.getBytes();
            BufferedImage decoded = analyzerService.decodeImage(imageBytes);

            byte[] ndwiBytes = null;
            String ndwiType = null;
            if (ndwiFile != null && !ndwiFile.isEmpty()) {
                ndwiBytes = ndwiFile.getBytes();
                analyzerService.decodeImage(ndwiBytes);
                ndwiType = ndwiFile.getContentType();
            }

            LocalDate captureDate = LocalDate.now();
            if (captureDateStr != null && !captureDateStr.isBlank()) {
                captureDate = LocalDate.parse(captureDateStr);
            }

            String cleanTitle = (title != null && !title.isBlank())
                    ? title.trim()
                    : (file.getOriginalFilename() != null ? file.getOriginalFilename() : "Análisis Satelital");

            SatelliteAnalysis analysis = SatelliteAnalysis.builder()
                    .title(cleanTitle)
                    .captureDate(captureDate)
                    .filterType(filterType != null ? filterType.toUpperCase() : "SWIR")
                    .status("PENDIENTE")
                    .imageData(imageBytes)
                    .imageContentType(file.getContentType())
                    .imageWidth(decoded.getWidth())
                    .imageHeight(decoded.getHeight())
                    .ndwiImageData(ndwiBytes)
                    .ndwiContentType(ndwiType)
                    .metersPerPixel(metersPerPixel != null && metersPerPixel > 0 ? metersPerPixel : 2.5)
                    .createdBy(auth != null ? auth.getName() : "SISTEMA")
                    .build();

            SatelliteAnalysis saved = analysisRepository.save(analysis);
            return ResponseEntity.ok(toDetailDto(saved, List.of()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", "Error al subir la imagen: " + e.getMessage()));
        }
    }

    @PostMapping("/{id}/analyze")
    @Transactional
    public ResponseEntity<?> analyzeImage(
            @PathVariable Long id,
            @RequestParam(value = "metersPerPixel", required = false) Double metersPerPixel
    ) {
        try {
            SatelliteAnalysis analysis = analysisRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Análisis no encontrado: " + id));

            if (metersPerPixel != null && metersPerPixel > 0) {
                analysis.setMetersPerPixel(metersPerPixel);
            }

            analyzerService.analyze(analysis);
            SatelliteAnalysis saved = analysisRepository.save(analysis);
            List<SatelliteZone> zones = zoneRepository.findByAnalysisIdOrderByAreaHectaresDesc(saved.getId());
            return ResponseEntity.ok(toDetailDto(saved, zones));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", "Error al analizar la imagen: " + e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> deleteAnalysis(@PathVariable Long id) {
        if (!analysisRepository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        analysisRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    private MediaType parseMediaType(String contentType) {
        if (contentType != null && !contentType.isBlank()) {
            try {
                return MediaType.parseMediaType(contentType);
            } catch (Exception ignored) {
            }
        }
        return MediaType.IMAGE_JPEG;
    }

    private AnalysisDetailDto toDetailDto(SatelliteAnalysis a, List<SatelliteZone> zones) {
        return AnalysisDetailDto.builder()
                .id(a.getId())
                .title(a.getTitle())
                .captureDate(a.getCaptureDate())
                .filterType(a.getFilterType())
                .status(a.getStatus())
                .imageWidth(a.getImageWidth())
                .imageHeight(a.getImageHeight())
                .hasNdwiImage(a.getNdwiImageData() != null && a.getNdwiImageData().length > 0)
                .metersPerPixel(a.getMetersPerPixel())
                .summaryText(a.getSummaryText())
                .createdBy(a.getCreatedBy())
                .createdAt(a.getCreatedAt())
                .zones(zones)
                .build();
    }

    @Data
    @Builder
    public static class AnalysisDetailDto {
        private Long id;
        private String title;
        private LocalDate captureDate;
        private String filterType;
        private String status;
        private Integer imageWidth;
        private Integer imageHeight;
        private Boolean hasNdwiImage;
        private Double metersPerPixel;
        private String summaryText;
        private String createdBy;
        private LocalDateTime createdAt;
        private List<SatelliteZone> zones;
    }
}
