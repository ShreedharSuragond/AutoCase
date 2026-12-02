package com.example.autocase.playwright;

import lombok.Data;

@Data
public class RecordedElementDto {
    /** Human label, e.g. Login button */
    private String name;
    /** css | testid | role | text | xpath | placeholder */
    private String selectorType = "css";
    /** Selector value, e.g. #login-btn or getByRole('button', { name: 'Login' }) */
    private String selector;
    /** click | fill | check | select | hover | assertVisible | assertText | press */
    private String action = "click";
    /** Value for fill/select/assertText */
    private String value;
    private String notes;
    private Integer orderIndex;
}
