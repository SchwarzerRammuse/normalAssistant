package com.normalassistant.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.normalassistant.auth.AuthService;
import com.normalassistant.auth.CurrentUser;
import com.normalassistant.auth.UserView;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 管理端用户管理接口。 */
@RestController
@RequestMapping("/api/manage/users")
public class ManageUserController {

    private final AuthService authService;

    public ManageUserController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping
    public List<UserView> list() {
        return authService.listUsers();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserView create(@Valid @RequestBody CreateUserRequest request) {
        return authService.createUser(request.username(), request.password(), request.role());
    }

    @PutMapping("/{userId}")
    public UserView update(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long userId,
            @RequestBody UpdateUserRequest request) {
        return authService.updateUser(
                currentUser.id(), userId, request.role(), request.enabled(), request.newPassword());
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long userId) {
        authService.deleteUser(currentUser.id(), userId);
    }

    public record CreateUserRequest(
            @NotBlank @Size(max = 32) String username,
            @NotBlank @Size(max = 128) String password,
            @NotBlank String role) {
    }

    public record UpdateUserRequest(
            @Size(max = 16) String role,
            Boolean enabled,
            @Size(max = 128) String newPassword) {
    }
}
