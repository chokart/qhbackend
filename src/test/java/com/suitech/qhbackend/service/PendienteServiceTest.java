package com.suitech.qhbackend.service;

import com.suitech.qhbackend.dto.PendienteRequest;
import com.suitech.qhbackend.dto.PendienteResponse;
import com.suitech.qhbackend.dto.PendienteUpdateRequest;
import com.suitech.qhbackend.model.Pendiente;
import com.suitech.qhbackend.model.PendienteCriticidad;
import com.suitech.qhbackend.model.PendienteStatus;
import com.suitech.qhbackend.repository.PendienteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PendienteServiceTest {

    @Mock
    private PendienteRepository repository;

    private PendienteService service;

    @BeforeEach
    void setUp() {
        service = new PendienteService(repository);
    }

    private void stubSaveEcho() {
        when(repository.save(any(Pendiente.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createSetsDefaultsAndCreator() {
        stubSaveEcho();
        PendienteRequest req = new PendienteRequest();
        req.setDetalle("  Revisar berma norte  ");
        req.setArea("Geotecnia");

        PendienteResponse res = service.create(req, "jperez");

        assertEquals("Revisar berma norte", res.getDetalle());
        assertEquals("Geotecnia", res.getArea());
        assertEquals(PendienteStatus.PENDIENTE, res.getEstado());
        assertEquals(PendienteCriticidad.MEDIO, res.getCriticidad());
        assertEquals(0, res.getAvance());
        assertEquals("jperez", res.getCreadoPor());
        assertNotNull(res.getFechaCreacion());
        assertTrue(res.getUpdates().isEmpty());
    }

    @Test
    void createStoresRequestedCriticidad() {
        stubSaveEcho();
        PendienteRequest req = new PendienteRequest();
        req.setDetalle("Reparar compuerta");
        req.setArea("Dique Principal");
        req.setCriticidad(PendienteCriticidad.ALTO);

        PendienteResponse res = service.create(req, "jperez");

        assertEquals(PendienteCriticidad.ALTO, res.getCriticidad());
    }

    @Test
    void updateChangesCriticidadOnlyWhenProvided() {
        Pendiente existente = Pendiente.builder()
                .id(9L)
                .detalle("Pendiente de prueba")
                .area("Planta")
                .estado(PendienteStatus.PENDIENTE)
                .criticidad(PendienteCriticidad.BAJO)
                .avance(15)
                .fechaCreacion(LocalDateTime.now().minusDays(2))
                .creadoPor("creador")
                .updates(new ArrayList<>())
                .build();
        when(repository.findById(9L)).thenReturn(Optional.of(existente));
        stubSaveEcho();

        PendienteRequest soloDetalle = new PendienteRequest();
        soloDetalle.setDetalle("Detalle actualizado");
        PendienteResponse trasDetalle = service.update(9L, soloDetalle, "mgarcia");
        assertEquals(PendienteCriticidad.BAJO, trasDetalle.getCriticidad());

        PendienteRequest cambiaCriticidad = new PendienteRequest();
        cambiaCriticidad.setCriticidad(PendienteCriticidad.ALTO);
        PendienteResponse trasCriticidad = service.update(9L, cambiaCriticidad, "mgarcia");
        assertEquals(PendienteCriticidad.ALTO, trasCriticidad.getCriticidad());
        assertEquals("Detalle actualizado", trasCriticidad.getDetalle());
    }

    @Test
    void createRejectsMissingFieldsAndInvalidProgress() {
        PendienteRequest sinDetalle = new PendienteRequest();
        sinDetalle.setArea("Laboratorio");
        assertThrows(IllegalArgumentException.class, () -> service.create(sinDetalle, "u"));

        PendienteRequest sinArea = new PendienteRequest();
        sinArea.setDetalle("Algo");
        assertThrows(IllegalArgumentException.class, () -> service.create(sinArea, "u"));

        PendienteRequest avanceInvalido = new PendienteRequest();
        avanceInvalido.setDetalle("Algo");
        avanceInvalido.setArea("Planta");
        avanceInvalido.setAvance(150);
        assertThrows(IllegalArgumentException.class, () -> service.create(avanceInvalido, "u"));
        verify(repository, never()).save(any());
    }

    @Test
    void addUpdateRecordsUserAndUpdatesProgress() {
        Pendiente existente = Pendiente.builder()
                .id(7L)
                .detalle("Pendiente de prueba")
                .area("Operaciones")
                .estado(PendienteStatus.PENDIENTE)
                .avance(10)
                .fechaCreacion(LocalDateTime.now().minusDays(1))
                .creadoPor("creador")
                .updates(new ArrayList<>())
                .build();
        when(repository.findById(7L)).thenReturn(Optional.of(existente));
        stubSaveEcho();

        PendienteUpdateRequest req = new PendienteUpdateRequest();
        req.setComentario("Se coordinó con guardia");
        req.setAvance(60);
        req.setEstado(PendienteStatus.EN_PROGRESO);

        PendienteResponse res = service.addUpdate(7L, req, "mgarcia");

        assertEquals(PendienteStatus.EN_PROGRESO, res.getEstado());
        assertEquals(60, res.getAvance());
        assertEquals("mgarcia", res.getActualizadoPor());
        assertNotNull(res.getFechaActualizacion());
        assertEquals(1, res.getUpdates().size());
        assertEquals("mgarcia", res.getUpdates().get(0).getUsuario());
        assertEquals("Se coordinó con guardia", res.getUpdates().get(0).getComentario());
        assertEquals(60, res.getUpdates().get(0).getAvance());
        assertNotNull(res.getUpdates().get(0).getFecha());
    }

    @Test
    void addUpdateValidatesCommentAndProgress() {
        Pendiente existente = Pendiente.builder()
                .id(8L).detalle("X").area("Y")
                .estado(PendienteStatus.PENDIENTE).avance(20)
                .fechaCreacion(LocalDateTime.now())
                .updates(new ArrayList<>())
                .build();
        when(repository.findById(8L)).thenReturn(Optional.of(existente));

        PendienteUpdateRequest vacio = new PendienteUpdateRequest();
        vacio.setComentario("   ");
        assertThrows(IllegalArgumentException.class, () -> service.addUpdate(8L, vacio, "u"));

        PendienteUpdateRequest negativo = new PendienteUpdateRequest();
        negativo.setComentario("Avance");
        negativo.setAvance(-5);
        assertThrows(IllegalArgumentException.class, () -> service.addUpdate(8L, negativo, "u"));

        assertThrows(NoSuchElementException.class, () -> service.addUpdate(999L, negativo, "u"));
    }

    @Test
    void deleteOnlyAllowsCreatorOrAdmin() {
        Pendiente p = Pendiente.builder().id(5L).creadoPor("ana").build();
        when(repository.findById(5L)).thenReturn(Optional.of(p));

        assertThrows(SecurityException.class, () -> service.delete(5L, "luis", false));
        verify(repository, never()).delete(any());

        service.delete(5L, "ana", false);
        verify(repository, times(1)).delete(p);

        service.delete(5L, "admin", true);
        verify(repository, times(2)).delete(p);
    }
}
