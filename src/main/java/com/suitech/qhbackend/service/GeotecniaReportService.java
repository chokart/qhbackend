package com.suitech.qhbackend.service;

import com.suitech.qhbackend.model.Cancha;
import com.suitech.qhbackend.model.CanchaCapa;
import com.suitech.qhbackend.model.CanchaStatus;
import com.suitech.qhbackend.repository.CanchaCapaRepository;
import com.suitech.qhbackend.repository.CanchaRepository;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class GeotecniaReportService {

    private final CanchaRepository canchaRepository;
    private final CanchaCapaRepository canchaCapaRepository;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class ImportReportResult {
        private int principalUpdated;
        private int lateralUpdated;
        private List<String> logMessages;
    }

    private enum CurrentSection {
        DIQUE_PRINCIPAL,
        DIQUE_LATERAL
    }

    // 1. Procesar Perfil PDF (Actualiza Niveles / Elevaciones en msnm)
    public ImportReportResult processPerfilPdf(MultipartFile file, String updatedBy) throws IOException {
        return processPerfilBytes(file.getBytes(), updatedBy);
    }

    public ImportReportResult processPerfilBytes(byte[] pdfBytes, String updatedBy) throws IOException {
        List<String> logs = new ArrayList<>();
        int principalCount = 0;

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            // 1) Asociación por coordenadas: cada etiqueta C-xx toma la etiqueta de elevación más cercana.
            Map<Integer, Double> principalHeights = extractHeightsByPosition(document);
            // 2) Respaldo por líneas de texto si el PDF no expone coordenadas utilizables.
            if (principalHeights.isEmpty()) {
                principalHeights = extractHeightsByLines(document);
            }

            for (Map.Entry<Integer, Double> entry : new TreeMap<>(principalHeights).entrySet()) {
                int num = entry.getKey();
                double height = entry.getValue();

                Cancha cancha = canchaRepository.findByNumber(num)
                        .orElseGet(() -> Cancha.builder().number(num).build());

                cancha.setCurrentHeight(height);
                cancha.setLastUpdatedBy(updatedBy != null ? updatedBy : "PERFIL_GEOTECNIA_PDF");
                canchaRepository.save(cancha);
                principalCount++;

                logs.add(String.format("Dique Principal C-%02d -> Elevación actual: %.2f msnm", num, height));
            }
        }

        if (principalCount == 0) {
            logs.add("⚠️ No se identificaron niveles de elevación legibles en el perfil PDF.");
        } else {
            logs.add(0, String.format("✅ Se actualizaron las alturas de %d canchas en el Dique Principal.", principalCount));
        }

        return new ImportReportResult(principalCount, 0, logs);
    }

    private static class PdfToken {
        final int page;
        final float x;
        final float y;
        final String text;
        int canchaNumber = -1;

        PdfToken(int page, float x, float y, String text) {
            this.page = page;
            this.x = x;
            this.y = y;
            this.text = text;
        }
    }

    private static class HeightCandidate {
        final int canchaNumber;
        final int elevationIndex;
        final double cost;

        HeightCandidate(int canchaNumber, int elevationIndex, double cost) {
            this.canchaNumber = canchaNumber;
            this.elevationIndex = elevationIndex;
            this.cost = cost;
        }
    }

    /**
     * Asocia cada etiqueta "C-xx" con la etiqueta de elevación (1xxx.xx) que le corresponde
     * usando la posición en el PDF (la elevación se dibuja justo debajo de su cancha).
     * Es más fiable que el orden de extracción del texto, donde una etiqueta vecina puede
     * quedar intercalada.
     */
    private Map<Integer, Double> extractHeightsByPosition(PDDocument document) throws IOException {
        List<PdfToken> tokens = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> textPositions) {
                if (text == null || textPositions == null || textPositions.isEmpty()) return;
                String trimmed = text.trim();
                if (trimmed.isEmpty()) return;
                TextPosition first = textPositions.get(0);
                tokens.add(new PdfToken(getCurrentPageNo(), first.getXDirAdj(), first.getYDirAdj(), trimmed));
            }
        };
        stripper.getText(document);

        Pattern canchaPattern = Pattern.compile("^C[-_ ]?(\\d{1,2})$", Pattern.CASE_INSENSITIVE);
        Pattern elevationPattern = Pattern.compile("\\b(1[0-2]\\d{2}\\.\\d{2})\\b");

        List<PdfToken> canchaTokens = new ArrayList<>();
        List<PdfToken> elevationTokens = new ArrayList<>();
        List<Double> elevationValues = new ArrayList<>();

        for (PdfToken token : tokens) {
            Matcher canchaMatcher = canchaPattern.matcher(token.text);
            if (canchaMatcher.find()) {
                int num = Integer.parseInt(canchaMatcher.group(1));
                if (num > 0 && num <= 30) {
                    token.canchaNumber = num;
                    canchaTokens.add(token);
                }
                continue;
            }
            Matcher elevMatcher = elevationPattern.matcher(token.text);
            if (elevMatcher.find()) {
                double val = Double.parseDouble(elevMatcher.group(1));
                if (val >= 1110.0 && val <= 1300.0 && val != 1220.0 && val != 1215.0) {
                    elevationTokens.add(token);
                    elevationValues.add(val);
                }
            }
        }

        // Candidatos (cancha, elevación) ordenados por cercanía; asignación voraz 1 a 1.
        List<HeightCandidate> candidates = new ArrayList<>();
        for (PdfToken c : canchaTokens) {
            for (int e = 0; e < elevationTokens.size(); e++) {
                PdfToken el = elevationTokens.get(e);
                if (el.page != c.page) continue;
                float dx = Math.abs(el.x - c.x);
                float dy = el.y - c.y; // positivo = etiqueta de elevación debajo de la cancha
                if (dx > 45f || dy <= 0f || dy > 60f) continue;
                candidates.add(new HeightCandidate(c.canchaNumber, e, dx * 1.5 + dy));
            }
        }
        candidates.sort(Comparator.comparingDouble(h -> h.cost));

        Map<Integer, Double> heights = new TreeMap<>();
        Set<Integer> usedCanchas = new HashSet<>();
        Set<Integer> usedElevations = new HashSet<>();
        for (HeightCandidate candidate : candidates) {
            if (usedCanchas.contains(candidate.canchaNumber) || usedElevations.contains(candidate.elevationIndex)) {
                continue;
            }
            usedCanchas.add(candidate.canchaNumber);
            usedElevations.add(candidate.elevationIndex);
            heights.put(candidate.canchaNumber, elevationValues.get(candidate.elevationIndex));
        }
        return heights;
    }

    /**
     * Respaldo por líneas de texto: busca una elevación en la misma línea o en las 2 líneas
     * anteriores/siguientes. Cada etiqueta de elevación se consume una sola vez.
     */
    private Map<Integer, Double> extractHeightsByLines(PDDocument document) throws IOException {
        Map<Integer, Double> heights = new HashMap<>();
        String fullText = new PDFTextStripper().getText(document);
        String[] lines = fullText.split("\\r?\\n");

        Pattern canchaTokenPattern = Pattern.compile("^C[-_ ]?(\\d{1,2})$", Pattern.CASE_INSENSITIVE);
        Pattern elevationPattern = Pattern.compile("\\b(1[0-2]\\d{2}\\.\\d{2})\\b");
        Set<Integer> usedElevationLines = new HashSet<>();
        int[] searchOffsets = {0, 1, -1, 2, -2};

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            Matcher canchaMatcher = canchaTokenPattern.matcher(line);
            if (!canchaMatcher.find()) continue;

            int canchaNum = Integer.parseInt(canchaMatcher.group(1));
            if (canchaNum <= 0 || canchaNum > 30) continue;
            if (heights.containsKey(canchaNum)) continue;

            for (int offset : searchOffsets) {
                int idx = i + offset;
                if (idx < 0 || idx >= lines.length || usedElevationLines.contains(idx)) continue;
                Matcher elevMatcher = elevationPattern.matcher(lines[idx].trim());
                if (elevMatcher.find()) {
                    double val = Double.parseDouble(elevMatcher.group(1));
                    if (val >= 1110.0 && val <= 1300.0 && val != 1220.0 && val != 1215.0) {
                        usedElevationLines.add(idx);
                        heights.put(canchaNum, val);
                        break;
                    }
                }
            }
        }
        return heights;
    }

    // 2. Procesar Reporte Canchas PDF (Actualiza Estados y Comentarios)
    public ImportReportResult processCanchasPdf(MultipartFile file, String updatedBy) throws IOException {
        return processCanchasBytes(file.getBytes(), updatedBy);
    }

    public ImportReportResult processCanchasBytes(byte[] pdfBytes, String updatedBy) throws IOException {
        List<String> logs = new ArrayList<>();
        List<String> skippedLogs = new ArrayList<>();
        int principalCount = 0;
        int lateralCount = 0;

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String fullText = stripper.getText(document);
            String[] lines = fullText.split("\\r?\\n");

            CurrentSection currentSection = CurrentSection.DIQUE_PRINCIPAL;
            // Acepta filas con o sin texto (p. ej. "C-27" solo) para poder reportar las que no traen estado.
            Pattern rowPattern = Pattern.compile("^C[-_ ]?(\\d{1,2})(?:\\s+(.*))?$", Pattern.CASE_INSENSITIVE);
            Pattern capaPattern = Pattern.compile("Capa\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
            // Solo los encabezados de sección reales ("Dique Principal", "Dique Lateral"),
            // no las menciones dentro del texto del correo.
            Pattern sectionPattern = Pattern.compile("^Dique\\s+(Principal|Lateral)\\b", Pattern.CASE_INSENSITIVE);

            Set<Integer> seenPrincipal = new TreeSet<>();
            Set<Integer> seenLateral = new TreeSet<>();

            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;

                Matcher sectionMatcher = sectionPattern.matcher(line);
                if (sectionMatcher.find()) {
                    currentSection = sectionMatcher.group(1).equalsIgnoreCase("lateral")
                            ? CurrentSection.DIQUE_LATERAL
                            : CurrentSection.DIQUE_PRINCIPAL;
                    continue;
                }

                Matcher matcher = rowPattern.matcher(line);
                if (!matcher.matches()) continue;

                int canchaNum = Integer.parseInt(matcher.group(1));
                if (canchaNum <= 0 || canchaNum > 30) continue;
                String rest = matcher.group(2) != null ? matcher.group(2).trim() : "";

                if (currentSection == CurrentSection.DIQUE_PRINCIPAL) {
                    if (!seenPrincipal.add(canchaNum)) continue;

                    CanchaStatus status = parseStatusFromToken(rest);
                    if (status == null) {
                        skippedLogs.add(String.format("Dique Principal C-%02d -> Sin estado en el PDF (se conserva el valor actual)", canchaNum));
                        continue;
                    }

                    String comment = extractCommentFromRest(rest, status);
                    Cancha cancha = canchaRepository.findByNumber(canchaNum)
                            .orElseGet(() -> Cancha.builder().number(canchaNum).build());

                    cancha.setStatus(status);
                    // El comentario se sincroniza con el reporte (si ya no viene, se limpia el anterior)
                    cancha.setComment(comment == null || comment.isEmpty() ? null : comment);
                    cancha.setLastUpdatedBy(updatedBy != null ? updatedBy : "CANCHAS_REPORT_PDF");
                    canchaRepository.save(cancha);
                    principalCount++;

                    logs.add(String.format("Dique Principal C-%02d -> Estado: %s %s",
                            canchaNum,
                            status,
                            (comment != null && !comment.isEmpty()) ? "| Comentario: " + comment : ""
                    ).trim());

                } else { // DIQUE LATERAL
                    if (!seenLateral.add(canchaNum)) continue;

                    Matcher capaMatcher = capaPattern.matcher(rest);
                    Integer capa = null;
                    if (capaMatcher.find()) {
                        capa = Integer.parseInt(capaMatcher.group(1));
                    }
                    String withoutCapa = capaMatcher.replaceFirst("").trim();

                    // Columnas del Dique Lateral: "Estado de la cancha", "Estado del talud" y "N° capa".
                    // El estado de la cancha es la primera frase; el talud (2da frase) se guarda como comentario.
                    // Así "Drenando. Compactado. Capa 5" queda DRENANDO y no COMPACTADO.
                    List<String> phrases = splitPhrases(withoutCapa);
                    String statusText = phrases.isEmpty() ? "" : phrases.get(0);
                    String taludText = phrases.size() > 1 ? String.join(". ", phrases.subList(1, phrases.size())) : "";

                    CanchaStatus status = parseStatusFromToken(statusText);
                    String talud = normalizeTalud(taludText);

                    // Filas de relleno ("…………..") o sin datos: no crear registros vacíos ni pisar los actuales
                    if (status == null && capa == null && talud.isEmpty()) {
                        skippedLogs.add(String.format("Dique Lateral C-%02d -> Sin estado en el PDF (se conserva el valor actual)", canchaNum));
                        continue;
                    }

                    CanchaCapa canchaCapa = canchaCapaRepository.findByNumber(canchaNum)
                            .orElseGet(() -> CanchaCapa.builder().number(canchaNum).build());

                    if (status != null) canchaCapa.setStatus(status);
                    if (capa != null) canchaCapa.setCurrentCapa(capa);
                    canchaCapa.setComment(talud.isEmpty() ? null : "Talud: " + talud + ".");
                    canchaCapa.setLastUpdatedBy(updatedBy != null ? updatedBy : "CANCHAS_REPORT_PDF");
                    canchaCapaRepository.save(canchaCapa);
                    lateralCount++;

                    StringBuilder detail = new StringBuilder("Estado: ")
                            .append(status != null ? status : "CONSERVADO");
                    if (capa != null) detail.append(" | Capa: ").append(capa);
                    if (!talud.isEmpty()) detail.append(" | Talud: ").append(talud);
                    logs.add(String.format("Dique Lateral C-%02d -> %s", canchaNum, detail));
                }
            }

            // Avisar de canchas que no aparecieron en el PDF (p. ej. Outlook corta filas al imprimir)
            addMissingWarning("Dique Principal", seenPrincipal, numbersOfCanchas(canchaRepository.findAll()), logs);
            addMissingWarning("Dique Lateral", seenLateral, numbersOfCanchasCapas(canchaCapaRepository.findAll()), logs);
        }

        if (principalCount == 0 && lateralCount == 0) {
            logs.add(0, "⚠️ No se identificaron filas con estado en el reporte PDF.");
        } else {
            logs.add(0, String.format("✅ Se actualizaron estados y comentarios de %d canchas en Dique Principal y %d en Dique Lateral.", principalCount, lateralCount));
        }
        logs.addAll(skippedLogs);

        return new ImportReportResult(principalCount, lateralCount, logs);
    }

    private List<String> splitPhrases(String text) {
        List<String> phrases = new ArrayList<>();
        if (text == null) return phrases;
        for (String part : text.split("\\.")) {
            String phrase = part.replaceAll("\\s+", " ").trim();
            if (!phrase.isEmpty()) phrases.add(phrase);
        }
        return phrases;
    }

    /**
     * Normaliza el estado del talud (Dique Lateral). Corrige erratas habituales del reporte
     * como "Compacatdo" y unifica mayúsculas/espacios.
     */
    private String normalizeTalud(String taludText) {
        String text = taludText == null ? "" : taludText.replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) return "";
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("perfil")) return "Por perfilar";
        if (lower.startsWith("por compact")) return "Por compactar";
        if (lower.contains("compac")) {
            return lower.endsWith("a") ? "Compactada" : "Compactado";
        }
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private List<Integer> numbersOfCanchas(List<Cancha> list) {
        List<Integer> numbers = new ArrayList<>();
        if (list == null) return numbers;
        for (Cancha c : list) {
            if (c != null && c.getNumber() != null) numbers.add(c.getNumber());
        }
        return numbers;
    }

    private List<Integer> numbersOfCanchasCapas(List<CanchaCapa> list) {
        List<Integer> numbers = new ArrayList<>();
        if (list == null) return numbers;
        for (CanchaCapa c : list) {
            if (c != null && c.getNumber() != null) numbers.add(c.getNumber());
        }
        return numbers;
    }

    private void addMissingWarning(String label, Set<Integer> seen, List<Integer> existingNumbers, List<String> logs) {
        if (seen.isEmpty()) return;
        int max = Collections.max(seen);
        if (existingNumbers != null) {
            for (Integer n : existingNumbers) {
                if (n != null && n > max && n <= 30) max = n;
            }
        }
        // Se espera la numeración completa 1..max (las canchas omitidas en medio también se reportan)
        List<Integer> missing = new ArrayList<>();
        for (int n = 1; n <= max; n++) {
            if (!seen.contains(n)) missing.add(n);
        }
        if (missing.isEmpty()) return;
        logs.add(String.format("⚠️ %s: no se encontraron en el PDF las canchas %s (se conservan sus datos actuales).",
                label, formatNumberRanges(missing)));
    }

    private String formatNumberRanges(List<Integer> numbers) {
        List<String> parts = new ArrayList<>();
        int start = numbers.get(0);
        int prev = start;
        for (int i = 1; i <= numbers.size(); i++) {
            int current = i < numbers.size() ? numbers.get(i) : Integer.MIN_VALUE;
            if (current != prev + 1) {
                if (start == prev) parts.add(String.format("C-%02d", start));
                else parts.add(String.format("C-%02d a C-%02d", start, prev));
                start = current;
            }
            prev = current;
        }
        return String.join(", ", parts);
    }

    private String extractCommentFromRest(String rest, CanchaStatus status) {
        if (rest == null || rest.trim().isEmpty()) return "";
        String text = rest.trim();

        // Quitar la palabra clave del estado del comentario
        String[] statusKeywords = {
                "Por ciclonear.", "Por ciclonear", "Cicloneando.", "Cicloneando",
                "Por compactar.", "Por compactar", "Compactado.", "Compactado", "Compactada.", "Compactada", "Finalizado.", "Finalizado",
                "Por preparar.", "Por preparar", "Drenando.", "Drenando",
                "STAND BY.", "STAND BY", "STANDBY.", "STANDBY", "OBSERVADA.", "OBSERVADA"
        };

        for (String kw : statusKeywords) {
            if (text.startsWith(kw)) {
                text = text.substring(kw.length()).trim();
                break;
            }
        }

        return text;
    }

    public CanchaStatus parseStatusFromToken(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        String lower = trimmed.toLowerCase();

        // 1. Simbología de Perfil Topográfico Geotecnia
        if (trimmed.equalsIgnoreCase("CYp") || trimmed.equalsIgnoreCase("CYP")) return CanchaStatus.STAND_BY;
        if (trimmed.equals("/Cy") || trimmed.equalsIgnoreCase("/cy")) return CanchaStatus.POR_CICLONEAR;
        if (trimmed.equals("Cy") || trimmed.equalsIgnoreCase("cy")) return CanchaStatus.CICLONEANDO;
        if (trimmed.equals("/Cp") || trimmed.equalsIgnoreCase("/cp")) return CanchaStatus.POR_COMPACTAR;
        if (trimmed.equals("Cp") || trimmed.equalsIgnoreCase("cp")) return CanchaStatus.COMPACTADO;
        if (trimmed.equals("/Pp") || trimmed.equalsIgnoreCase("/pp")) return CanchaStatus.POR_PREPARAR_BERMA;
        if (trimmed.equals("Dr") || trimmed.equalsIgnoreCase("dr")) return CanchaStatus.DRENANDO;
        if (trimmed.equalsIgnoreCase("Sb")) return CanchaStatus.STAND_BY;
        if (trimmed.equalsIgnoreCase("Obs")) return CanchaStatus.OBSERVADA;

        // 2. Palabras completas en reportes tabulares
        if (lower.contains("por ciclonear")) return CanchaStatus.POR_CICLONEAR;
        if (lower.contains("cicloneando")) return CanchaStatus.CICLONEANDO;
        if (lower.contains("por compactar")) return CanchaStatus.POR_COMPACTAR;
        if (lower.contains("compactado") || lower.contains("compactada") || lower.contains("finalizado")) return CanchaStatus.COMPACTADO;
        if (lower.contains("por preparar")) return CanchaStatus.POR_PREPARAR_BERMA;
        if (lower.contains("drenando")) return CanchaStatus.DRENANDO;
        if (lower.contains("stand by") || lower.contains("standby")) return CanchaStatus.STAND_BY;
        if (lower.contains("observada")) return CanchaStatus.OBSERVADA;

        return null;
    }
}
