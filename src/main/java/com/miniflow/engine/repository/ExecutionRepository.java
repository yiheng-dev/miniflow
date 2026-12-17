package com.miniflow.engine.repository;

import com.miniflow.engine.entity.ExecutionEntity;
import com.miniflow.engine.entity.TokenStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExecutionRepository extends JpaRepository<ExecutionEntity, String> {

    List<ExecutionEntity> findByInstanceId(String instanceId);

    List<ExecutionEntity> findByInstanceIdAndStatus(String instanceId, TokenStatus status);

    List<ExecutionEntity> findByInstanceIdAndNodeIdAndStatus(String instanceId, String nodeId, TokenStatus status);
}
