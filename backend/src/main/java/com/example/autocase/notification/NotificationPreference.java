package com.example.autocase.notification;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "notification_preferences")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NotificationPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 120)
    private String userEmail;

    @Builder.Default
    private boolean generationEvents = true;

    @Builder.Default
    private boolean validationEvents = true;

    @Builder.Default
    private boolean deliveryEvents = true;

    @Builder.Default
    private boolean reviewEvents = true;

    @Builder.Default
    private boolean emailEnabled = false;

    @UpdateTimestamp
    private LocalDateTime updatedAt;
}
