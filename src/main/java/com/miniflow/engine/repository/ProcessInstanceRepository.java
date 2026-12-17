package com.miniflow.engine.repository;

import com.miniflow.engine.entity.ProcessInstanceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProcessInstanceRepository extends JpaRepository<ProcessInstanceEntity, String> {

    List<ProcessInstanceEntity> findAllByOrderByStartTimeDesc();
}
