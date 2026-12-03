package com.buildingmanager.user;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.charset.StandardCharsets;
@RestController @RequestMapping("/users/me/password") @RequiredArgsConstructor
public class PasswordChangeController {
 private final EntityManager em;
 private final PasswordEncoder encoder;
 public record Request(@NotBlank String currentPassword,@NotBlank @Size(min=8,max=72) String newPassword,@NotBlank String confirmPassword){}
 @PutMapping @ResponseStatus(HttpStatus.NO_CONTENT) @Transactional
 public void change(@Valid @RequestBody Request request,Authentication auth){
  if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User principal)||principal.getId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Please sign in again.");
  var user=em.find(User.class,principal.getId(),LockModeType.PESSIMISTIC_WRITE);
  if(user==null||user.isDeleted()||!user.isEnabled())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Please sign in again.");
  if(!encoder.matches(request.currentPassword(),user.getPassword()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The current password is incorrect.");
  if(!request.newPassword().equals(request.confirmPassword()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The passwords do not match.");
  if(request.newPassword().getBytes(StandardCharsets.UTF_8).length>72||!request.newPassword().matches("(?s)(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9])(?=.*[^a-zA-Z0-9]).{8,72}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use at least 8 characters with uppercase, lowercase, a number and a special character.");
  if(encoder.matches(request.newPassword(),user.getPassword()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a different password from your current password.");
  user.setPassword(encoder.encode(request.newPassword()));
 }
}
