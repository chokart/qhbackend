package com.suitech.qhbackend.model;

import java.time.LocalDateTime;

public interface CanchaCycleTarget {
    CanchaStatus getStatus();
    void setStatus(CanchaStatus status);

    Boolean getLabApproved();
    void setLabApproved(Boolean labApproved);
    String getLabApprovedBy();
    void setLabApprovedBy(String labApprovedBy);
    LocalDateTime getLabApprovedAt();
    void setLabApprovedAt(LocalDateTime labApprovedAt);

    Boolean getGeoApproved();
    void setGeoApproved(Boolean geoApproved);
    String getGeoApprovedBy();
    void setGeoApprovedBy(String geoApprovedBy);
    LocalDateTime getGeoApprovedAt();
    void setGeoApprovedAt(LocalDateTime geoApprovedAt);

    void setLastUpdatedBy(String lastUpdatedBy);
}
