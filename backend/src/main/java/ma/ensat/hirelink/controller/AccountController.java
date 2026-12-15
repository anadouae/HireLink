package ma.ensat.hirelink.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import ma.ensat.hirelink.dto.AuthDtos;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.security.RefreshCookies;
import ma.ensat.hirelink.service.AccountProfileService;
import ma.ensat.hirelink.service.AccountService;
import ma.ensat.hirelink.service.AuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Sécurité du compte (utilisateur connecté, tous rôles). Les actions sensibles demandent une ré-authentification. */
@RestController
@RequestMapping("/api/v1/account")
@Tag(name = "Compte", description = "Profil du compte connecté, photo et préférences.")
public class AccountController {

    private final AccountService account;
    private final AccountProfileService profile;
    private final RefreshCookies cookies;

    public AccountController(AccountService account, AccountProfileService profile, RefreshCookies cookies) {
        this.account = account;
        this.profile = profile;
        this.cookies = cookies;
    }

    @Operation(summary = "Profile")
    @GetMapping("/profile")
    public Map<String, Object> profile(@AuthenticationPrincipal User user) {
        return profile.profile(user);
    }

    @Operation(summary = "Update profile")
    @PutMapping("/profile")
    public Map<String, Object> updateProfile(@AuthenticationPrincipal User user, @RequestBody Map<String, String> body) {
        return profile.update(user, body.get("firstName"), body.get("lastName"), body.get("email"), body.get("currentPassword"));
    }

    /** Demande de changement d’e-mail (mot de passe + OTP vers la nouvelle adresse). */
    @Operation(summary = "Email change request")
    @PostMapping("/email/change-request")
    public Map<String, Object> emailChangeRequest(@AuthenticationPrincipal User user, @RequestBody Map<String, String> body) {
        return profile.requestEmailChange(user, body.get("email"), body.get("currentPassword"));
    }

    @Operation(summary = "Email confirm")
    @PostMapping("/email/confirm")
    public Map<String, Object> emailConfirm(@AuthenticationPrincipal User user, @RequestBody Map<String, String> body) {
        return profile.confirmEmailChange(user, body.get("code"));
    }

    @Operation(summary = "Avatar")
    @GetMapping("/avatar")
    public ResponseEntity<byte[]> avatar(@AuthenticationPrincipal User user) {
        // 204 = pas de photo (comportement attendu) ; évite un 404 bruyant dans la console du navigateur.
        return profile.findAvatar(user)
                .map(photo -> ResponseEntity.ok()
                        .header("Cache-Control", "private, no-store")
                        .contentType(org.springframework.http.MediaType.parseMediaType(photo.getContentType()))
                        .body(photo.getData()))
                .orElseGet(() -> ResponseEntity.noContent().header("Cache-Control", "private, no-store").build());
    }

    @Operation(summary = "Upload avatar")
    @PostMapping(value = "/avatar", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadAvatar(@AuthenticationPrincipal User user, @RequestParam("file") org.springframework.web.multipart.MultipartFile file) throws java.io.IOException {
        profile.saveAvatar(user, file.getBytes(), file.getContentType());
        return Map.of("hasAvatar", true);
    }

    @Operation(summary = "Delete avatar")
    @DeleteMapping("/avatar")
    public Map<String, Object> deleteAvatar(@AuthenticationPrincipal User user) {
        profile.deleteAvatar(user);
        return Map.of("hasAvatar", false);
    }

    @Operation(summary = "Logins")
    @GetMapping("/logins")
    public List<Map<String, Object>> logins(@AuthenticationPrincipal User user) {
        return profile.logins(user);
    }

    @Operation(summary = "Security")
    @GetMapping("/security")
    public Map<String, Object> security(@AuthenticationPrincipal User user) {
        return account.summary(user);
    }

    @Operation(summary = "Reauth otp")
    @PostMapping("/otp")
    public AuthDtos.Message reauthOtp(@AuthenticationPrincipal User user) {
        account.requestReauthOtp(user);
        return new AuthDtos.Message("Code envoyé.");
    }

    @Operation(summary = "Change password")
    @PostMapping("/password")
    public AuthDtos.Message changePassword(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.ChangePassword body) {
        account.changePassword(user, body, AuthService.currentSessionId());
        return new AuthDtos.Message("Mot de passe modifié. Vos autres appareils ont été déconnectés.");
    }

    // ---- sessions ----

    @Operation(summary = "Sessions")
    @GetMapping("/sessions")
    public List<Map<String, Object>> sessions(@AuthenticationPrincipal User user) {
        return account.listSessions(user, AuthService.currentSessionId());
    }

    @Operation(summary = "Revoke")
    @DeleteMapping("/sessions/{id}")
    public Map<String, Object> revoke(@AuthenticationPrincipal User user, @PathVariable String id) {
        account.revokeSession(user, id);
        return Map.of("status", "REVOKED");
    }

    @Operation(summary = "Revoke others")
    @PostMapping("/sessions/revoke-others")
    public Map<String, Object> revokeOthers(@AuthenticationPrincipal User user) {
        return Map.of("revoked", account.revokeOthers(user, AuthService.currentSessionId()));
    }

    @Operation(summary = "Revoke all")
    @PostMapping("/sessions/revoke-all")
    public ResponseEntity<Map<String, Object>> revokeAll(@AuthenticationPrincipal User user, HttpServletRequest req, HttpServletResponse res) {
        int n = account.revokeAll(user);
        cookies.clear(res, req);
        return ResponseEntity.ok(Map.of("revoked", n));
    }

    // ---- double authentification ----

    @Operation(summary = "Mfa setup")
    @PostMapping("/mfa/setup")
    public Map<String, Object> mfaSetup(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.Reauth body) {
        return account.mfaSetup(user, body);
    }

    @Operation(summary = "Mfa enable")
    @PostMapping("/mfa/enable")
    public Map<String, Object> mfaEnable(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.MfaCode body) {
        return Map.of("backupCodes", account.mfaEnable(user, body.code()));
    }

    @Operation(summary = "Mfa disable")
    @PostMapping("/mfa/disable")
    public AuthDtos.Message mfaDisable(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.MfaCode body) {
        account.mfaDisable(user, body);
        return new AuthDtos.Message("Double authentification désactivée.");
    }

    @Operation(summary = "Backup codes")
    @PostMapping("/mfa/backup-codes")
    public Map<String, Object> backupCodes(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.MfaCode body) {
        return Map.of("backupCodes", account.regenerateBackupCodes(user, body));
    }

    // ---- passkeys ----

    @Operation(summary = "Passkey options")
    @PostMapping("/passkeys/options")
    public Map<String, Object> passkeyOptions(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.PasskeyRegisterStart body) {
        return account.passkeyStart(user, body);
    }

    @Operation(summary = "Passkey add")
    @PostMapping("/passkeys")
    public AuthDtos.Message passkeyAdd(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.PasskeyFinish body) {
        account.passkeyFinish(user, body);
        return new AuthDtos.Message("Passkey ajoutée.");
    }

    @Operation(summary = "Passkey remove")
    @PostMapping("/passkeys/{id}/remove")
    public AuthDtos.Message passkeyRemove(@AuthenticationPrincipal User user, @PathVariable Long id, @Valid @RequestBody AuthDtos.Reauth body) {
        account.passkeyRemove(user, id, body);
        return new AuthDtos.Message("Passkey supprimée.");
    }

    // ---- désactivation / effacement ----

    @Operation(summary = "Deactivate")
    @PostMapping("/deactivate")
    public ResponseEntity<AuthDtos.Message> deactivate(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.Reauth body,
                                                       HttpServletRequest req, HttpServletResponse res) {
        account.deactivate(user, body);
        cookies.clear(res, req);
        return ResponseEntity.ok(new AuthDtos.Message("Compte désactivé."));
    }

    @Operation(summary = "Erase")
    @PostMapping("/erase")
    public ResponseEntity<AuthDtos.Message> erase(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.Reauth body,
                                                  HttpServletRequest req, HttpServletResponse res) {
        account.erase(user, body);
        cookies.clear(res, req);
        return ResponseEntity.ok(new AuthDtos.Message("Vos données personnelles ont été effacées."));
    }
}
