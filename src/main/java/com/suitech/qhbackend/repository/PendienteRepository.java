package com.suitech.qhbackend.repository;

import com.suitech.qhbackend.model.Pendiente;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PendienteRepository extends JpaRepository<Pendiente, Long> {
    List<Pendiente> findAllByOrderByFechaCreacionDescIdDesc();
}
