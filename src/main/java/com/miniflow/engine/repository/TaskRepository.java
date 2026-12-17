package com.miniflow.engine.repository;

import com.miniflow.engine.entity.TaskEntity;
import com.miniflow.engine.entity.TaskStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskRepository extends JpaRepository<TaskEntity, String> {

    List<TaskEntity> findByAssigneeAndStatusOrderByCreatedAtDesc(String assignee, TaskStatus status);

    List<TaskEntity> findByInstanceIdAndStatus(String instanceId, TaskStatus status);

    List<TaskEntity> findByTokenId(String tokenId);

    List<TaskEntity> findByTokenIdAndStatus(String tokenId, TaskStatus status);
}
