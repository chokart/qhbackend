package com.suitech.qhbackend.repository;

import com.suitech.qhbackend.model.PendienteUpdate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PendienteUpdateRepository extends JpaRepository<PendienteUpdate, Long> {
    List<PendienteUpdate> findByPendienteIdOrderByFechaAscIdAsc(Long pendienteId);
}
