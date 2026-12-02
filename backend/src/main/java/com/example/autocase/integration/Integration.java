package com.example.autocase.integration;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "integrations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Integration {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String userEmail;

    /** JIRA, GITLAB, or GITHUB */
    @Column(nullable = false, length = 30)
    private String provider;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "DISCONNECTED";

    @Column(length = 255)
    private String siteUrl;

    @Column(length = 120)
    private String displayName;

    /** Demo mode never stores real tokens — placeholder only. */
    @Column(length = 120)
    private String demoAccount;

    /** OAuth / PAT access token for live API calls (GitHub login, etc.). */
    @Column(columnDefinition = "TEXT")
    private String accessToken;

    @Column(length = 120)
    private String externalLogin;

    /** Provider resource id (e.g. Atlassian cloudId). */
    @Column(length = 120)
    private String externalId;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;
}
