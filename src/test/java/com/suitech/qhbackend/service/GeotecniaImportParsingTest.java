package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.Cancha;
import com.suitech.qhbackend.model.CanchaCapa;
import com.suitech.qhbackend.model.CanchaStatus;
import com.suitech.qhbackend.repository.CanchaCapaRepository;
import com.suitech.qhbackend.repository.CanchaRepository;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pruebas autocontenidas (PDF generado en memoria) del importador de reportes de Geotecnia.
 */
public class GeotecniaImportParsingTest {

    private byte[] createPdf(String... lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 9);
                cs.setLeading(11);
                cs.newLineAtOffset(40, 750);
                for (String line : lines) {
                    if (line != null && !line.isEmpty()) cs.showText(line);
                    cs.newLine();
                }
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private Map<Integer, Cancha> newCanchaStore(List<Integer> existingNumbers) {
        Map<Integer, Cancha> store = new LinkedHashMap<>();
        for (Integer n : existingNumbers) {
            store.put(n, Cancha.builder().number(n).currentHeight(0.0).build());
        }
        return store;
    }

    private Map<Integer, CanchaCapa> newCapaStore(List<Integer> existingNumbers) {
        Map<Integer, CanchaCapa> store = new LinkedHashMap<>();
        for (Integer n : existingNumbers) {
            store.put(n, CanchaCapa.builder().number(n).currentCapa(1).build());
        }
        return store;
    }

    private CanchaRepository mockCanchaRepo(Map<Integer, Cancha> store) {
        CanchaRepository repo = mock(CanchaRepository.class);
        when(repo.findByNumber(anyInt())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.<Integer>getArgument(0))));
        when(repo.save(any(Cancha.class))).thenAnswer(inv -> {
            Cancha c = inv.getArgument(0);
            store.put(c.getNumber(), c);
            return c;
        });
        when(repo.findAll()).thenAnswer(inv -> new ArrayList<>(store.values()));
        return repo;
    }

    private CanchaCapaRepository mockCapaRepo(Map<Integer, CanchaCapa> store) {
        CanchaCapaRepository repo = mock(CanchaCapaRepository.class);
        when(repo.findByNumber(anyInt())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.<Integer>getArgument(0))));
        when(repo.save(any(CanchaCapa.class))).thenAnswer(inv -> {
            CanchaCapa c = inv.getArgument(0);
            store.put(c.getNumber(), c);
            return c;
        });
        when(repo.findAll()).thenAnswer(inv -> new ArrayList<>(store.values()));
        return repo;
    }

    @Test
    public void canchasPdfParsesStatusesTaludCapaAndWarnsMissingRows() throws Exception {
        Map<Integer, Cancha> canchas = newCanchaStore(List.of(1, 2, 3, 4, 5, 6));
        // C-01 tenía un comentario de un reporte anterior que ya no viene en el PDF nuevo
        canchas.get(1).setStatus(CanchaStatus.DRENANDO);
        canchas.get(1).setComment("Comentario antiguo");
        Map<Integer, CanchaCapa> capas = newCapaStore(List.of(1, 2, 3, 4, 5, 6, 7, 8));
        capas.get(5).setStatus(CanchaStatus.OBSERVADA);

        GeotecniaReportService service = new GeotecniaReportService(mockCanchaRepo(canchas), mockCapaRepo(capas));

        byte[] pdf = createPdf(
                "Dique Principal",
                "Estado de canchas.",
                "Canchas Estado de la cancha Comentario",
                "C-01 Por compactar.",
                "C-02 Cicloneando. Dren N.",
                "C-03 Por ciclonear. Dren N. STAND BY",
                "C-04",
                "Dique Lateral",
                "Estado de canchas y Talud",
                "Canchas Estado de la cancha Estado del talud",
                "N capa",
                "del",
                "talud",
                "C-01 Drenando. Compactado. Capa 1",
                "C-02 Cicloneando. Compactado. Capa 4",
                "C-03 Por ciclonear. Compacatdo. Capa 5",
                "C-04 Por preparar. Por perfilar. Capa 2",
                "C-05 ..........",
                "C-06"
        );

        GeotecniaReportService.ImportReportResult result = service.processCanchasBytes(pdf, "TEST_USER");

        assertEquals(3, result.getPrincipalUpdated(), "solo las filas con estado del Dique Principal cuentan como actualizadas");
        assertEquals(4, result.getLateralUpdated(), "las filas de relleno no deben contarse ni crear registros");

        // Dique Principal
        assertEquals(CanchaStatus.POR_COMPACTAR, canchas.get(1).getStatus());
        assertNull(canchas.get(1).getComment(), "el comentario anterior debe limpiarse si el PDF nuevo no trae comentario");
        assertEquals(CanchaStatus.CICLONEANDO, canchas.get(2).getStatus());
        assertEquals("Dren N.", canchas.get(2).getComment());
        assertEquals(CanchaStatus.POR_CICLONEAR, canchas.get(3).getStatus());
        assertEquals("Dren N. STAND BY", canchas.get(3).getComment());
        assertNull(canchas.get(4).getStatus(), "C-04 no trae estado: se conserva sin cambios");

        // Dique Lateral: la primera frase es el estado de la cancha; la segunda, el estado del talud
        assertEquals(CanchaStatus.DRENANDO, capas.get(1).getStatus());
        assertEquals(1, capas.get(1).getCurrentCapa());
        assertEquals("Talud: Compactado.", capas.get(1).getComment());

        assertEquals(CanchaStatus.CICLONEANDO, capas.get(2).getStatus());
        assertEquals(4, capas.get(2).getCurrentCapa());
        assertEquals("Talud: Compactado.", capas.get(2).getComment());

        assertEquals(CanchaStatus.POR_CICLONEAR, capas.get(3).getStatus());
        assertEquals(5, capas.get(3).getCurrentCapa());
        assertEquals("Talud: Compactado.", capas.get(3).getComment(), "corrige la errata 'Compacatdo'");

        assertEquals(CanchaStatus.POR_PREPARAR_BERMA, capas.get(4).getStatus());
        assertEquals(2, capas.get(4).getCurrentCapa());
        assertEquals("Talud: Por perfilar.", capas.get(4).getComment());

        assertEquals(CanchaStatus.OBSERVADA, capas.get(5).getStatus(), "fila de relleno: se conserva el estado actual");
        assertEquals(1, capas.get(5).getCurrentCapa());
        assertNull(capas.get(5).getComment());
        assertEquals(8, capas.size(), "no se crean registros nuevos con filas de relleno");

        String allLogs = String.join("\n", result.getLogMessages());
        assertTrue(allLogs.contains("Dique Principal: no se encontraron en el PDF las canchas C-05 a C-06"), allLogs);
        assertTrue(allLogs.contains("Dique Lateral: no se encontraron en el PDF las canchas C-07 a C-08"), allLogs);
        assertTrue(allLogs.contains("Dique Principal C-04 -> Sin estado en el PDF"), allLogs);
        assertTrue(allLogs.contains("Dique Lateral C-06 -> Sin estado en el PDF"), allLogs);
    }

    @Test
    public void perfilPdfUpdatesHeightsFromNearbyLabels() throws Exception {
        Map<Integer, Cancha> canchas = newCanchaStore(List.of(1, 2, 3, 4, 5, 6));
        Map<Integer, CanchaCapa> capas = new LinkedHashMap<>();
        GeotecniaReportService service = new GeotecniaReportService(mockCanchaRepo(canchas), mockCapaRepo(capas));

        byte[] pdf = createPdf(
                "PERFIL LONGITUDINAL DE CANCHAS DEL DIQUE PRINCIPAL",
                "1240",
                "1235",
                "C-01",
                "1170.50",
                "C-02",
                "1180.25",
                "C-03",
                "1190.00",
                "1240",
                "C-04",
                "1215",
                "1166.56",
                "C-05"
        );

        GeotecniaReportService.ImportReportResult result = service.processPerfilBytes(pdf, "TEST_USER");

        assertEquals(4, result.getPrincipalUpdated());
        assertEquals(0, result.getLateralUpdated());
        assertEquals(1170.50, canchas.get(1).getCurrentHeight(), 0.0001);
        assertEquals(1180.25, canchas.get(2).getCurrentHeight(), 0.0001);
        assertEquals(1190.00, canchas.get(3).getCurrentHeight(), 0.0001);
        assertEquals(1166.56, canchas.get(4).getCurrentHeight(), 0.0001);

        // C-05 no tiene elevación asociada: no debe inventarse un valor
        assertEquals(0.0, canchas.get(5).getCurrentHeight(), 0.0001);
    }
}
