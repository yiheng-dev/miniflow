package com.miniflow.engine.repository;

import com.miniflow.engine.entity.ApprovalRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApprovalRecordRepository extends JpaRepository<ApprovalRecordEntity, String> {

    List<ApprovalRecordEntity> findByInstanceIdOrderByCreatedAtAsc(String instanceId);
}
