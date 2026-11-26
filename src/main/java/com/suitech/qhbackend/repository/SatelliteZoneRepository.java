package com.suitech.qhbackend.repository;

import com.suitech.qhbackend.model.SatelliteZone;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SatelliteZoneRepository extends JpaRepository<SatelliteZone, Long> {
    List<SatelliteZone> findByAnalysisIdOrderByAreaHectaresDesc(Long analysisId);
    void deleteByAnalysisId(Long analysisId);
}
