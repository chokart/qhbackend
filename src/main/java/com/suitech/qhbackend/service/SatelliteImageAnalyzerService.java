package com.suitech.qhbackend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.suitech.qhbackend.model.SatelliteAnalysis;
import com.suitech.qhbackend.model.SatelliteZone;
import com.suitech.qhbackend.model.SatelliteZoneCategory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.*;
import java.util.List;

@Service
@Slf4j
public class SatelliteImageAnalyzerService {

    private static final int MAX_WORK_WIDTH = 480;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    // Sentinel value in grid for UI chrome bars (e.g. Copernicus Browser top/bottom bars)
    private static final int IGNORE_CAT = -1;

    public BufferedImage decodeImage(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("La imagen está vacía.");
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
        if (img == null) {
            throw new IllegalArgumentException("No se pudo decodificar la imagen. Formatos soportados: JPG, PNG, TIFF.");
        }
        return img;
    }

    public void analyze(SatelliteAnalysis analysis) throws IOException {
        BufferedImage origImg = decodeImage(analysis.getImageData());
        int origW = origImg.getWidth();
        int origH = origImg.getHeight();
        analysis.setImageWidth(origW);
        analysis.setImageHeight(origH);

        BufferedImage ndwiImg = null;
        if (analysis.getNdwiImageData() != null && analysis.getNdwiImageData().length > 0) {
            try {
                ndwiImg = decodeImage(analysis.getNdwiImageData());
            } catch (Exception e) {
                log.warn("No se pudo decodificar la imagen NDWI opcional: {}", e.getMessage());
            }
        }

        int workW = Math.min(origW, MAX_WORK_WIDTH);
        int workH = Math.max(1, (int) Math.round((double) origH * workW / origW));
        BufferedImage workImg = resizeImage(origImg, workW, workH);

        double scaleX = (double) origW / workW;
        double scaleY = (double) origH / workH;
        double pixelAreaOrigPerWork = scaleX * scaleY;
        double mpp = analysis.getMetersPerPixel() != null && analysis.getMetersPerPixel() > 0
                ? analysis.getMetersPerPixel() : 2.5;
        double hectaresPerOrigPixel = (mpp * mpp) / 10_000.0;

        // 1. Detectar barras de interfaz superior/inferior (Copernicus Browser)
        int topIgnoreRows = detectTopChromeRows(workImg);
        int bottomIgnoreRows = detectBottomChromeRows(workImg);

        // 2. Clasificación píxel a píxel
        SatelliteZoneCategory[] categories = SatelliteZoneCategory.values();
        int[][] grid = new int[workH][workW];
        int validPixels = 0;

        for (int y = 0; y < workH; y++) {
            boolean isChromeRow = (y < topIgnoreRows) || (y >= workH - bottomIgnoreRows);
            for (int x = 0; x < workW; x++) {
                if (isChromeRow) {
                    grid[y][x] = IGNORE_CAT;
                    continue;
                }
                int rgb = workImg.getRGB(x, y);
                SatelliteZoneCategory cat = classifySwirPixel(rgb);
                if (cat == null) {
                    // Coberturas que ya no se identifican (suelo/roca/terreno y sin clasificar)
                    grid[y][x] = IGNORE_CAT;
                    continue;
                }
                grid[y][x] = cat.ordinal();
                validPixels++;
            }
        }

        if (validPixels == 0) {
            validPixels = workW * workH;
        }

        // 3. Suavizado morfológico (filtro de mayoría 3x3, 2 pasadas)
        grid = majorityFilter(grid, workW, workH, categories.length);
        grid = majorityFilter(grid, workW, workH, categories.length);

        // 4. Componentes conexos + Vectorización a polígonos
        int[][] compMap = new int[workH][workW];
        int minComponentPixels = Math.max(18, (int) Math.round(validPixels * 0.0012));
        int nextCompId = 1;

        List<SatelliteZone> detectedZones = new ArrayList<>();
        Map<SatelliteZoneCategory, Integer> catCounters = new EnumMap<>(SatelliteZoneCategory.class);

        int[] dx4 = {1, -1, 0, 0};
        int[] dy4 = {0, 0, 1, -1};

        for (int y = 0; y < workH; y++) {
            for (int x = 0; x < workW; x++) {
                int catIdx = grid[y][x];
                if (catIdx < 0 || compMap[y][x] != 0) {
                    continue;
                }

                // BFS para extraer componente conexo
                int compId = nextCompId++;
                List<int[]> pixels = new ArrayList<>();
                Queue<int[]> queue = new ArrayDeque<>();
                queue.add(new int[]{x, y});
                compMap[y][x] = compId;

                int minX = x, maxX = x, minY = y, maxY = y;

                while (!queue.isEmpty()) {
                    int[] p = queue.poll();
                    int px = p[0], py = p[1];
                    pixels.add(p);
                    if (px < minX) minX = px;
                    if (px > maxX) maxX = px;
                    if (py < minY) minY = py;
                    if (py > maxY) maxY = py;

                    for (int k = 0; k < 4; k++) {
                        int nx = px + dx4[k];
                        int ny = py + dy4[k];
                        if (nx >= 0 && nx < workW && ny >= 0 && ny < workH
                                && compMap[ny][nx] == 0 && grid[ny][nx] == catIdx) {
                            compMap[ny][nx] = compId;
                            queue.add(new int[]{nx, ny});
                        }
                    }
                }

                if (pixels.size() < minComponentPixels) {
                    continue;
                }

                SatelliteZoneCategory cat = categories[catIdx];

                // Trazar contorno externo (Moore-Neighbor Tracing)
                List<double[]> contour = traceOuterContour(compMap, compId, x, y, workW, workH);
                if (contour.size() < 3) {
                    contour = Arrays.asList(
                            new double[]{minX, minY},
                            new double[]{maxX + 1, minY},
                            new double[]{maxX + 1, maxY + 1},
                            new double[]{minX, maxY + 1}
                    );
                } else {
                    contour = simplifyDouglasPeucker(contour, 1.6);
                    if (contour.size() < 3) {
                        contour = Arrays.asList(
                                new double[]{minX, minY},
                                new double[]{maxX + 1, minY},
                                new double[]{maxX + 1, maxY + 1},
                                new double[]{minX, maxY + 1}
                        );
                    }
                }

                // Convertir a coordenadas CRS.Simple de Leaflet [[lat(y), lng(x)], ...]
                List<List<Double>> leafletCoords = new ArrayList<>(contour.size());
                for (double[] pt : contour) {
                    double ox = Math.min(origW, Math.max(0.0, pt[0] * scaleX));
                    double oy = Math.min(origH, Math.max(0.0, origH - (pt[1] * scaleY)));
                    leafletCoords.add(Arrays.asList(round1(oy), round1(ox)));
                }

                double areaOrigPx = pixels.size() * pixelAreaOrigPerWork;
                double areaHa = areaOrigPx * hectaresPerOrigPixel;

                boolean ndwiConfirmed = false;
                if (ndwiImg != null && (cat == SatelliteZoneCategory.AGUA_SUPERFICIAL || cat == SatelliteZoneCategory.RELAVE_HUMEDO)) {
                    ndwiConfirmed = checkNdwiWaterConfirmation(ndwiImg, pixels, workW, workH);
                }

                int idxNum = catCounters.getOrDefault(cat, 0) + 1;
                catCounters.put(cat, idxNum);

                String coordsJson = OBJECT_MAPPER.writeValueAsString(leafletCoords);

                SatelliteZone zone = SatelliteZone.builder()
                        .analysis(analysis)
                        .category(cat)
                        .label(cat.getDisplayName() + " #" + idxNum)
                        .color(cat.getDefaultColor())
                        .ndwiConfirmed(ndwiConfirmed)
                        .areaPixels(round1(areaOrigPx))
                        .areaHectares(round2(areaHa))
                        .percentage(0.0)
                        .coordinatesJson(coordsJson)
                        .build();

                detectedZones.add(zone);
            }
        }

        // Ordenar por área descendente y conservar hasta 60 zonas principales
        detectedZones.sort((a, b) -> Double.compare(b.getAreaHectares(), a.getAreaHectares()));
        if (detectedZones.size() > 60) {
            detectedZones = new ArrayList<>(detectedZones.subList(0, 60));
        }

        // Porcentajes solo para Agua Superficial y Relave Húmedo / Saturado:
        // se calculan sobre la suma de ambas categorías (entre las dos = 100%).
        normalizeFocusPercentages(detectedZones);

        analysis.getZones().clear();
        analysis.getZones().addAll(detectedZones);
        analysis.setStatus("ANALIZADO");
        analysis.setSummaryText(buildInterpretationSummary(detectedZones, ndwiImg != null));
    }

    static boolean isPercentageCategory(SatelliteZoneCategory category) {
        return category == SatelliteZoneCategory.AGUA_SUPERFICIAL
                || category == SatelliteZoneCategory.RELAVE_HUMEDO
                || category == SatelliteZoneCategory.RELAVE_SECO;
    }

    /**
     * Calcula el porcentaje únicamente para las zonas de AGUA_SUPERFICIAL, RELAVE_HUMEDO y
     * RELAVE_SECO usando como 100% la suma de las áreas de esas tres categorías. El resto de
     * categorías queda con porcentaje 0 porque no participa del cálculo solicitado.
     */
    void normalizeFocusPercentages(List<SatelliteZone> zones) {
        double focusArea = 0.0;
        for (SatelliteZone z : zones) {
            if (isPercentageCategory(z.getCategory())) {
                focusArea += z.getAreaHectares() != null ? z.getAreaHectares() : 0.0;
            }
        }

        for (SatelliteZone z : zones) {
            if (isPercentageCategory(z.getCategory()) && focusArea > 0) {
                double area = z.getAreaHectares() != null ? z.getAreaHectares() : 0.0;
                z.setPercentage(round2(area * 100.0 / focusArea));
            } else {
                z.setPercentage(0.0);
            }
        }
    }

    /**
     * Clasificación cromática calibrada para Sentinel-2 L2A en composición SWIR (Copernicus Browser).
     */
    private SatelliteZoneCategory classifySwirPixel(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        float[] hsb = Color.RGBtoHSB(r, g, b, null);
        float hue = hsb[0] * 360f; // 0..360
        float sat = hsb[1];        // 0..1
        float val = hsb[2];        // 0..1

        // 1. Agua superficial: azul intenso / violeta oscuro (fuerte absorción SWIR)
        if (hue >= 204f && hue <= 285f && sat >= 0.24f && val >= 0.10f && b > r + 15) {
            return SatelliteZoneCategory.AGUA_SUPERFICIAL;
        }
        if (hue >= 195f && hue < 204f && sat >= 0.45f && val < 0.52f && b > r + 25) {
            return SatelliteZoneCategory.AGUA_SUPERFICIAL;
        }

        // 2. Relave húmedo: verde azulado / turquesa oscuro
        if (hue >= 145f && hue <= 205f && sat >= 0.20f && val >= 0.12f && val < 0.68f && (g >= r || b >= r)) {
            return SatelliteZoneCategory.RELAVE_HUMEDO;
        }

        // 3. Relave expuesto / sedimentos brillantes: celeste claro / cian muy claro / blanco-azulado
        if (hue >= 148f && hue <= 215f && sat >= 0.08f && val >= 0.68f) {
            return SatelliteZoneCategory.RELAVE_EXPUESTO;
        }
        if (val >= 0.84f && sat < 0.18f && b >= r - 12) {
            return SatelliteZoneCategory.RELAVE_EXPUESTO;
        }

        // 4. Relave seco / consolidado: marrón grisáceo, rosado-grisáceo, gris medio dentro del vaso
        if ((sat < 0.26f && val >= 0.22f && val < 0.78f)
                || ((hue >= 330f || hue < 28f) && sat >= 0.06f && sat <= 0.38f && val >= 0.22f && val < 0.74f)) {
            return SatelliteZoneCategory.RELAVE_SECO;
        }

        // Suelo / roca / terreno y "otro / sin clasificar" ya no se identifican.
        return null;
    }

    private boolean checkNdwiWaterConfirmation(BufferedImage ndwiImg, List<int[]> workPixels, int workW, int workH) {
        int ndwiW = ndwiImg.getWidth();
        int ndwiH = ndwiImg.getHeight();
        int waterHits = 0;
        int step = Math.max(1, workPixels.size() / 200);
        int sampled = 0;

        for (int i = 0; i < workPixels.size(); i += step) {
            int[] p = workPixels.get(i);
            int nx = Math.min(ndwiW - 1, (int) Math.round((double) p[0] * ndwiW / workW));
            int ny = Math.min(ndwiH - 1, (int) Math.round((double) p[1] * ndwiH / workH));
            int rgb = ndwiImg.getRGB(nx, ny);
            int r = (rgb >> 16) & 0xFF;
            int g = (rgb >> 8) & 0xFF;
            int b = rgb & 0xFF;
            float[] hsb = Color.RGBtoHSB(r, g, b, null);
            float hue = hsb[0] * 360f;
            float sat = hsb[1];

            if (hue >= 185f && hue <= 265f && sat >= 0.20f && b > r + 15) {
                waterHits++;
            }
            sampled++;
        }

        return sampled > 0 && ((double) waterHits / sampled) >= 0.30;
    }

    private int detectTopChromeRows(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        int maxCheck = Math.min(h / 8, 28);
        int chromeRows = 0;

        for (int y = 0; y < maxCheck; y++) {
            double sumBright = 0;
            for (int x = 0; x < w; x += 2) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                sumBright += (r + g + b) / (3.0 * 255.0);
            }
            double avg = sumBright / (w / 2.0);
            if (avg < 0.30) {
                chromeRows = y + 1;
            } else {
                break;
            }
        }
        return chromeRows;
    }

    private int detectBottomChromeRows(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        int maxCheck = Math.min(h / 12, 16);
        int chromeRows = 0;

        for (int offset = 0; offset < maxCheck; offset++) {
            int y = h - 1 - offset;
            double sumBright = 0;
            for (int x = 0; x < w; x += 2) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                sumBright += (r + g + b) / (3.0 * 255.0);
            }
            double avg = sumBright / (w / 2.0);
            if (avg < 0.25) {
                chromeRows = offset + 1;
            } else {
                break;
            }
        }
        return chromeRows;
    }

    private int[][] majorityFilter(int[][] src, int w, int h, int numCategories) {
        int[][] dst = new int[h][w];
        int[] counts = new int[numCategories];

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (src[y][x] == IGNORE_CAT) {
                    dst[y][x] = IGNORE_CAT;
                    continue;
                }
                Arrays.fill(counts, 0);
                int bestCat = src[y][x];
                int bestCount = 0;

                for (int dy = -1; dy <= 1; dy++) {
                    int ny = y + dy;
                    if (ny < 0 || ny >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx;
                        if (nx < 0 || nx >= w) continue;
                        int c = src[ny][nx];
                        if (c >= 0) {
                            counts[c]++;
                            if (counts[c] > bestCount) {
                                bestCount = counts[c];
                                bestCat = c;
                            }
                        }
                    }
                }
                dst[y][x] = bestCat;
            }
        }
        return dst;
    }

    /**
     * Moore-Neighbor Tracing para extraer el contorno exterior ordenado de una región conexa.
     */
    private List<double[]> traceOuterContour(int[][] compMap, int compId, int startX, int startY, int w, int h) {
        // 8 direcciones en sentido horario empezando desde Oeste (izquierda)
        int[] dx = {-1, -1, 0, 1, 1, 1, 0, -1};
        int[] dy = {0, -1, -1, -1, 0, 1, 1, 1};

        List<double[]> contour = new ArrayList<>();
        int cx = startX;
        int cy = startY;
        int enterDir = 0; // Venimos desde la izquierda (Oeste)

        contour.add(new double[]{cx + 0.5, cy + 0.5});

        int maxSteps = w * h * 2;
        for (int step = 0; step < maxSteps; step++) {
            boolean foundNext = false;
            int searchStart = (enterDir + 1) % 8;

            for (int i = 0; i < 8; i++) {
                int dir = (searchStart + i) % 8;
                int nx = cx + dx[dir];
                int ny = cy + dy[dir];

                if (nx >= 0 && nx < w && ny >= 0 && ny < h && compMap[ny][nx] == compId) {
                    // Nuevo punto de contorno
                    if (nx == startX && ny == startY && contour.size() > 2) {
                        return contour;
                    }
                    contour.add(new double[]{nx + 0.5, ny + 0.5});
                    // Dirección desde la que entramos al nuevo píxel (opuesta a dir)
                    enterDir = (dir + 4) % 8;
                    cx = nx;
                    cy = ny;
                    foundNext = true;
                    break;
                }
            }

            if (!foundNext) {
                break;
            }
        }
        return contour;
    }

    private List<double[]> simplifyDouglasPeucker(List<double[]> points, double epsilon) {
        if (points.size() < 4) {
            return points;
        }
        double maxDist = 0;
        int index = 0;
        double[] first = points.get(0);
        double[] last = points.get(points.size() - 1);

        for (int i = 1; i < points.size() - 1; i++) {
            double d = perpendicularDistance(points.get(i), first, last);
            if (d > maxDist) {
                maxDist = d;
                index = i;
            }
        }

        if (maxDist > epsilon) {
            List<double[]> left = simplifyDouglasPeucker(points.subList(0, index + 1), epsilon);
            List<double[]> right = simplifyDouglasPeucker(points.subList(index, points.size()), epsilon);

            List<double[]> result = new ArrayList<>(left.size() + right.size() - 1);
            result.addAll(left.subList(0, left.size() - 1));
            result.addAll(right);
            return result;
        } else {
            return Arrays.asList(first, last);
        }
    }

    private double perpendicularDistance(double[] pt, double[] lineStart, double[] lineEnd) {
        double dx = lineEnd[0] - lineStart[0];
        double dy = lineEnd[1] - lineStart[1];
        double mag = Math.hypot(dx, dy);
        if (mag == 0) {
            return Math.hypot(pt[0] - lineStart[0], pt[1] - lineStart[1]);
        }
        return Math.abs(dy * pt[0] - dx * pt[1] + lineEnd[0] * lineStart[1] - lineEnd[1] * lineStart[0]) / mag;
    }

    private BufferedImage resizeImage(BufferedImage original, int targetW, int targetH) {
        BufferedImage resized = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = resized.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(original, 0, 0, targetW, targetH, null);
        g.dispose();
        return resized;
    }

    private String buildInterpretationSummary(List<SatelliteZone> zones, boolean hasNdwi) {
        Map<SatelliteZoneCategory, Double> areaByCat = new EnumMap<>(SatelliteZoneCategory.class);
        boolean anyNdwiConfirmed = false;

        for (SatelliteZone z : zones) {
            areaByCat.merge(z.getCategory(), z.getAreaHectares(), Double::sum);
            if (Boolean.TRUE.equals(z.getNdwiConfirmed())) {
                anyNdwiConfirmed = true;
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Se detectaron %d zonas principales en la imagen satelital. ", zones.size()));

        double waterHa = areaByCat.getOrDefault(SatelliteZoneCategory.AGUA_SUPERFICIAL, 0.0);
        double wetHa = areaByCat.getOrDefault(SatelliteZoneCategory.RELAVE_HUMEDO, 0.0);
        double dryHa = areaByCat.getOrDefault(SatelliteZoneCategory.RELAVE_SECO, 0.0);
        double expHa = areaByCat.getOrDefault(SatelliteZoneCategory.RELAVE_EXPUESTO, 0.0);
        double focusHa = waterHa + wetHa + dryHa;

        if (focusHa > 0) {
            double[] pct = distributeOneDecimalPercentages(waterHa, wetHa, dryHa);
            sb.append(String.format("Agua superficial: %.2f ha (%.1f%%). ", waterHa, pct[0]));
            sb.append(String.format("Relave húmedo/saturado: %.2f ha (%.1f%%). ", wetHa, pct[1]));
            sb.append(String.format("Relave seco consolidado: %.2f ha (%.1f%%). ", dryHa, pct[2]));
            sb.append("Los porcentajes se calculan solo entre estas tres categorías (suma = 100%). ");
        } else {
            sb.append("No se detectó agua superficial, relave húmedo/saturado ni relave seco consolidado, por lo que no hay porcentaje que calcular. ");
        }

        if (expHa > 0) {
            sb.append(String.format("Relave expuesto/sedimentos: %.2f ha (sin porcentaje). ", expHa));
        }

        if (hasNdwi) {
            sb.append(anyNdwiConfirmed
                    ? "Contraste NDWI aplicado: se confirmó presencia de agua superficial en las zonas resaltadas."
                    : "Contraste NDWI aplicado: baja coincidencia espectral de agua libre; revisar contraste de la imagen NDWI.");
        } else {
            sb.append("Nota: el filtro SWIR no permite afirmar por sí solo agua libre frente a relave húmedo; sube una imagen NDWI de referencia para mayor confirmación.");
        }

        return sb.toString().trim();
    }

    /**
     * Reparte 100% en décimas (un decimal) usando el método del mayor resto, de modo que
     * la suma de los porcentajes mostrados sea exactamente 100.0.
     */
    static double[] distributeOneDecimalPercentages(double... parts) {
        int n = parts.length;
        double[] result = new double[n];
        double total = 0.0;
        for (double v : parts) {
            total += Math.max(0.0, v);
        }
        if (total <= 0.0 || n == 0) {
            return result;
        }

        int[] tenths = new int[n];
        double[] remainders = new double[n];
        int assigned = 0;
        for (int i = 0; i < n; i++) {
            double exact = Math.max(0.0, parts[i]) * 1000.0 / total;
            tenths[i] = (int) Math.floor(exact);
            remainders[i] = exact - tenths[i];
            assigned += tenths[i];
        }

        int remaining = 1000 - assigned;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Double.compare(remainders[b], remainders[a]));
        for (int k = 0; k < remaining; k++) {
            tenths[order[k % n]]++;
        }
        for (int i = 0; i < n; i++) {
            result[i] = tenths[i] / 10.0;
        }
        return result;
    }

    private double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }

    private double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
