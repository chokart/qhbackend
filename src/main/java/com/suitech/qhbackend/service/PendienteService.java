package com.suitech.qhbackend.service;

import com.suitech.qhbackend.dto.PendienteRequest;
import com.suitech.qhbackend.dto.PendienteResponse;
import com.suitech.qhbackend.dto.PendienteUpdateRequest;
import com.suitech.qhbackend.model.Pendiente;
import com.suitech.qhbackend.model.PendienteCriticidad;
import com.suitech.qhbackend.model.PendienteStatus;
import com.suitech.qhbackend.model.PendienteUpdate;
import com.suitech.qhbackend.repository.PendienteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PendienteService {

    private final PendienteRepository repository;

    @Transactional(readOnly = true)
    public List<PendienteResponse> list() {
        return repository.findAllByOrderByFechaCreacionDescIdDesc().stream()
                .map(PendienteResponse::from)
                .toList();
    }

    @Transactional
    public PendienteResponse create(PendienteRequest request, String username) {
        String detalle = clean(request.getDetalle());
        if (detalle.isEmpty()) {
            throw new IllegalArgumentException("El detalle del pendiente es obligatorio.");
        }
        String area = clean(request.getArea());
        if (area.isEmpty()) {
            throw new IllegalArgumentException("El área del pendiente es obligatoria.");
        }

        Pendiente pendiente = Pendiente.builder()
                .detalle(detalle)
                .area(area)
                .fechaCreacion(LocalDateTime.now())
                .estado(request.getEstado() != null ? request.getEstado() : PendienteStatus.PENDIENTE)
                .criticidad(request.getCriticidad() != null ? request.getCriticidad() : PendienteCriticidad.MEDIO)
                .avance(validateAvance(request.getAvance(), 0))
                .creadoPor(username)
                .build();
        return PendienteResponse.from(repository.save(pendiente));
    }

    @Transactional
    public PendienteResponse update(Long id, PendienteRequest request, String username) {
        Pendiente pendiente = find(id);

        if (request.getDetalle() != null) {
            String detalle = clean(request.getDetalle());
            if (detalle.isEmpty()) {
                throw new IllegalArgumentException("El detalle del pendiente es obligatorio.");
            }
            pendiente.setDetalle(detalle);
        }
        if (request.getArea() != null) {
            String area = clean(request.getArea());
            if (area.isEmpty()) {
                throw new IllegalArgumentException("El área del pendiente es obligatoria.");
            }
            pendiente.setArea(area);
        }
        if (request.getEstado() != null) {
            pendiente.setEstado(request.getEstado());
        }
        if (request.getCriticidad() != null) {
            pendiente.setCriticidad(request.getCriticidad());
        }
        if (request.getAvance() != null) {
            pendiente.setAvance(validateAvance(request.getAvance(), pendiente.getAvance()));
        }

        pendiente.setActualizadoPor(username);
        pendiente.setFechaActualizacion(LocalDateTime.now());
        return PendienteResponse.from(repository.save(pendiente));
    }

    @Transactional
    public PendienteResponse addUpdate(Long id, PendienteUpdateRequest request, String username) {
        Pendiente pendiente = find(id);
        String comentario = clean(request.getComentario());
        if (comentario.isEmpty()) {
            throw new IllegalArgumentException("El detalle de la actualización es obligatorio.");
        }

        int avance = validateAvance(request.getAvance(), pendiente.getAvance());
        LocalDateTime now = LocalDateTime.now();

        PendienteUpdate update = PendienteUpdate.builder()
                .pendiente(pendiente)
                .comentario(comentario)
                .usuario(username)
                .fecha(now)
                .avance(avance)
                .build();
        pendiente.getUpdates().add(update);

        if (request.getAvance() != null) {
            pendiente.setAvance(avance);
        }
        if (request.getEstado() != null) {
            pendiente.setEstado(request.getEstado());
        }
        pendiente.setActualizadoPor(username);
        pendiente.setFechaActualizacion(now);

        Pendiente saved = repository.save(pendiente);
        repository.flush(); // garantiza id/fecha de la actualización antes de responder
        return PendienteResponse.from(saved);
    }

    @Transactional
    public void delete(Long id, String username, boolean isAdmin) {
        Pendiente pendiente = find(id);
        if (!isAdmin && !Objects.equals(pendiente.getCreadoPor(), username)) {
            throw new SecurityException("Solo el creador del pendiente o un ADMIN pueden eliminarlo.");
        }
        repository.delete(pendiente);
    }

    private Pendiente find(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Pendiente no encontrado (id " + id + ")."));
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static int validateAvance(Integer value, Integer fallback) {
        int v = value != null ? value : (fallback != null ? fallback : 0);
        if (v < 0 || v > 100) {
            throw new IllegalArgumentException("El avance debe estar entre 0 y 100.");
        }
        return v;
    }
}
