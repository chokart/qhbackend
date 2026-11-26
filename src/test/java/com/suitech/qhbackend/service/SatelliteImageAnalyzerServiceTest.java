package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.SatelliteAnalysis;
import com.suitech.qhbackend.model.SatelliteZone;
import com.suitech.qhbackend.model.SatelliteZoneCategory;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SatelliteImageAnalyzerServiceTest {

    @Test
    void testAnalyzeRealSentinelSwirImage() throws Exception {
        Path imgPath = Path.of("D:/PROYECTOS/qh/2026-11-16-00_00_2026-11-16-23_59_Sentinel-2_L2A_SWIR.jpg");
        if (!Files.exists(imgPath)) {
            return;
        }

        byte[] bytes = Files.readAllBytes(imgPath);
        SatelliteImageAnalyzerService service = new SatelliteImageAnalyzerService();

        SatelliteAnalysis analysis = SatelliteAnalysis.builder()
                .title("Embalse Quebrada Honda - Test")
                .filterType("SWIR")
                .imageData(bytes)
                .metersPerPixel(2.5)
                .build();

        service.analyze(analysis);

        assertEquals("ANALIZADO", analysis.getStatus());
        assertNotNull(analysis.getImageWidth());
        assertNotNull(analysis.getImageHeight());
        assertFalse(analysis.getZones().isEmpty(), "Debe detectar zonas automáticamente");
        assertNotNull(analysis.getSummaryText());

        Map<SatelliteZoneCategory, Long> counts = analysis.getZones().stream()
                .collect(Collectors.groupingBy(SatelliteZone::getCategory, Collectors.counting()));

        System.out.println("Dimensiones: " + analysis.getImageWidth() + "x" + analysis.getImageHeight());
        System.out.println("Zonas detectadas: " + analysis.getZones().size());
        System.out.println("Por categoría: " + counts);
        System.out.println("Resumen: " + analysis.getSummaryText());

        assertTrue(counts.containsKey(SatelliteZoneCategory.AGUA_SUPERFICIAL), "Debe detectar agua superficial");
        assertTrue(counts.containsKey(SatelliteZoneCategory.RELAVE_HUMEDO), "Debe detectar relave húmedo");
        assertTrue(counts.containsKey(SatelliteZoneCategory.SUELO_ROCA), "Debe detectar suelo/roca");

        for (SatelliteZone z : analysis.getZones()) {
            assertNotNull(z.getCoordinatesJson());
            assertTrue(z.getCoordinatesJson().startsWith("[["));
            assertTrue(z.getAreaHectares() >= 0);
        }
    }
}
