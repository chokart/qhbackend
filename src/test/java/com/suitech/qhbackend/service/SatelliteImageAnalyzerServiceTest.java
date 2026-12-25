package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.SatelliteAnalysis;
import com.suitech.qhbackend.model.SatelliteZone;
import com.suitech.qhbackend.model.SatelliteZoneCategory;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
        assertFalse(counts.containsKey(SatelliteZoneCategory.SUELO_ROCA), "No debe identificar suelo/roca/terreno");
        assertFalse(counts.containsKey(SatelliteZoneCategory.OTRO), "No debe identificar zonas sin clasificar");

        for (SatelliteZone z : analysis.getZones()) {
            assertNotNull(z.getCoordinatesJson());
            assertTrue(z.getCoordinatesJson().startsWith("[["));
            assertTrue(z.getAreaHectares() >= 0);
        }

        double focusPctSum = analysis.getZones().stream()
                .filter(z -> z.getCategory() == SatelliteZoneCategory.AGUA_SUPERFICIAL
                        || z.getCategory() == SatelliteZoneCategory.RELAVE_HUMEDO)
                .mapToDouble(SatelliteZone::getPercentage)
                .sum();
        assertEquals(100.0, focusPctSum, 0.5, "Agua superficial + relave húmedo debe sumar 100%");
        analysis.getZones().stream()
                .filter(z -> z.getCategory() != SatelliteZoneCategory.AGUA_SUPERFICIAL
                        && z.getCategory() != SatelliteZoneCategory.RELAVE_HUMEDO)
                .forEach(z -> assertEquals(0.0, z.getPercentage(), 0.001,
                        "Otras categorías no deben tener porcentaje"));
    }

    @Test
    void focusPercentagesOnlyUseWaterAndWetTailingsAndSum100() {
        SatelliteImageAnalyzerService service = new SatelliteImageAnalyzerService();
        List<SatelliteZone> zones = new ArrayList<>(List.of(
                SatelliteZone.builder().category(SatelliteZoneCategory.AGUA_SUPERFICIAL).areaHectares(10.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.AGUA_SUPERFICIAL).areaHectares(20.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.RELAVE_HUMEDO).areaHectares(70.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.SUELO_ROCA).areaHectares(100.0).percentage(99.0).build()
        ));

        service.normalizeFocusPercentages(zones);

        assertEquals(10.0, zones.get(0).getPercentage(), 0.001);
        assertEquals(20.0, zones.get(1).getPercentage(), 0.001);
        assertEquals(70.0, zones.get(2).getPercentage(), 0.001);
        assertEquals(0.0, zones.get(3).getPercentage(), 0.001);
        double water = zones.get(0).getPercentage() + zones.get(1).getPercentage();
        double wet = zones.get(2).getPercentage();
        assertEquals(100.0, water + wet, 0.001);
    }

    @Test
    void focusPercentagesAreZeroWhenNoWaterOrWetTailings() {
        SatelliteImageAnalyzerService service = new SatelliteImageAnalyzerService();
        List<SatelliteZone> zones = new ArrayList<>(List.of(
                SatelliteZone.builder().category(SatelliteZoneCategory.SUELO_ROCA).areaHectares(50.0).percentage(80.0).build()
        ));

        service.normalizeFocusPercentages(zones);

        assertEquals(0.0, zones.get(0).getPercentage(), 0.001);
    }
}
