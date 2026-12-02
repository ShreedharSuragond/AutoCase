package com.example.autocase.user;

import lombok.Data;

@Data
public class UpdateUserRequest {
    private String status;
    private String role;
    private String team;
}
