package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.SatelliteAnalysis;
import com.suitech.qhbackend.model.SatelliteZone;
import com.suitech.qhbackend.model.SatelliteZoneCategory;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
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
                        || z.getCategory() == SatelliteZoneCategory.RELAVE_HUMEDO
                        || z.getCategory() == SatelliteZoneCategory.RELAVE_SECO)
                .mapToDouble(SatelliteZone::getPercentage)
                .sum();
        assertEquals(100.0, focusPctSum, 0.5, "Agua superficial + relave húmedo + relave seco debe sumar 100%");
        analysis.getZones().stream()
                .filter(z -> z.getCategory() != SatelliteZoneCategory.AGUA_SUPERFICIAL
                        && z.getCategory() != SatelliteZoneCategory.RELAVE_HUMEDO
                        && z.getCategory() != SatelliteZoneCategory.RELAVE_SECO)
                .forEach(z -> assertEquals(0.0, z.getPercentage(), 0.001,
                        "Categorías fuera del cálculo no deben tener porcentaje"));
    }

    @Test
    void focusPercentagesUseWaterWetAndDryTailingsAndSum100() {
        SatelliteImageAnalyzerService service = new SatelliteImageAnalyzerService();
        List<SatelliteZone> zones = new ArrayList<>(List.of(
                SatelliteZone.builder().category(SatelliteZoneCategory.AGUA_SUPERFICIAL).areaHectares(10.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.AGUA_SUPERFICIAL).areaHectares(20.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.RELAVE_HUMEDO).areaHectares(30.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.RELAVE_SECO).areaHectares(40.0).percentage(99.0).build(),
                SatelliteZone.builder().category(SatelliteZoneCategory.SUELO_ROCA).areaHectares(100.0).percentage(99.0).build()
        ));

        service.normalizeFocusPercentages(zones);

        assertEquals(10.0, zones.get(0).getPercentage(), 0.001);
        assertEquals(20.0, zones.get(1).getPercentage(), 0.001);
        assertEquals(30.0, zones.get(2).getPercentage(), 0.001);
        assertEquals(40.0, zones.get(3).getPercentage(), 0.001);
        assertEquals(0.0, zones.get(4).getPercentage(), 0.001);
        double total = zones.get(0).getPercentage() + zones.get(1).getPercentage()
                + zones.get(2).getPercentage() + zones.get(3).getPercentage();
        assertEquals(100.0, total, 0.001);
    }

    @Test
    void oneDecimalDistributionAlwaysSumsExactly100() {
        double[] thirds = SatelliteImageAnalyzerService.distributeOneDecimalPercentages(1.0, 1.0, 1.0);
        assertEquals(100.0, Arrays.stream(thirds).sum(), 0.0001);
        assertArrayEquals(new double[]{33.4, 33.3, 33.3}, thirds, 0.001);

        double[] pct = SatelliteImageAnalyzerService.distributeOneDecimalPercentages(36.23, 125.24, 341.53, 141.85);
        assertEquals(100.0, Arrays.stream(pct).sum(), 0.0001);
        assertTrue(pct[0] > 0 && pct[1] > 0 && pct[2] > pct[0]);
    }

    @Test
    void focusPercentagesAreZeroWhenNoFocusCategories() {
        SatelliteImageAnalyzerService service = new SatelliteImageAnalyzerService();
        List<SatelliteZone> zones = new ArrayList<>(List.of(
                SatelliteZone.builder().category(SatelliteZoneCategory.SUELO_ROCA).areaHectares(50.0).percentage(80.0).build()
        ));

        service.normalizeFocusPercentages(zones);

        assertEquals(0.0, zones.get(0).getPercentage(), 0.001);
    }
}
