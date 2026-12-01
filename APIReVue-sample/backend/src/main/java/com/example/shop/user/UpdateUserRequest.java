package com.example.shop.user;

import jakarta.validation.constraints.Email;

/** Classic bean on purpose — APIReVue reads fields of records and classes. */
public class UpdateUserRequest {

    @Email
    private String email;
    private Integer age;
    private String displayName;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public Integer getAge() { return age; }
    public void setAge(Integer age) { this.age = age; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
}
