package com.example.autocase.project;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProjectRepository extends JpaRepository<Project, UUID> {
    Optional<Project> findByProjectKeyIgnoreCase(String key);
    List<Project> findAllByOrderByCreatedAtDesc();
    Optional<Project> findFirstBySourceRepoUrlIgnoreCase(String sourceRepoUrl);
    Optional<Project> findFirstBySourceGitlabProjectIdIgnoreCase(String sourceGitlabProjectId);
}
