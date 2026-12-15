package ma.ensat.hirelink.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import ma.ensat.hirelink.dto.AuthDtos;
import ma.ensat.hirelink.dto.AuthResponse;
import ma.ensat.hirelink.dto.AuthResult;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.RefreshCookies;
import ma.ensat.hirelink.service.AuditService;
import ma.ensat.hirelink.service.AuthService;
import ma.ensat.hirelink.service.GoogleTokenService;
import ma.ensat.hirelink.service.LegalConsentService;
import ma.ensat.hirelink.service.PasswordResetService;
import ma.ensat.hirelink.service.SessionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentification", description = "Inscription, connexion, OTP, mot de passe et sessions.")
public class AuthController {

    private final AuthService authService;
    private final GoogleTokenService googleTokenService;
    private final LegalConsentService legalConsent;
    private final PasswordResetService passwordReset;
    private final RefreshCookies cookies;
    private final SessionService sessions;
    private final AuditService audit;

    @Value("${hirelink.google.client-id:}")
    private String googleClientId;

    public AuthController(AuthService authService, GoogleTokenService googleTokenService, LegalConsentService legalConsent,
                          PasswordResetService passwordReset, RefreshCookies cookies, SessionService sessions,
                          AuditService audit) {
        this.authService = authService;
        this.googleTokenService = googleTokenService;
        this.legalConsent = legalConsent;
        this.passwordReset = passwordReset;
        this.cookies = cookies;
        this.sessions = sessions;
        this.audit = audit;
    }

    private ResponseEntity<AuthResponse> respond(AuthResult r, HttpServletRequest req, HttpServletResponse res) {
        if (r.refreshToken() != null) cookies.write(res, req, r.refreshToken(), r.refreshMaxAgeSeconds());
        return ResponseEntity.ok(r.body());
    }

    @Operation(summary = "Config")
    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("googleClientId", googleClientId == null ? "" : googleClientId);
        m.put("googleConfigured", googleTokenService.isConfigured());
        m.put("googleDevBypass", googleTokenService.isDevBypass());
        m.put("frictionless", true);
        m.put("methods", new String[]{"email_otp", "password", "google", "passkey", "totp"});
        m.putAll(legalConsent.publicVersions());
        return m;
    }

    @Operation(summary = "Legal")
    @GetMapping("/legal")
    public Map<String, Object> legal() {
        return legalConsent.publicVersions();
    }

    @Operation(summary = "My legal acceptances")
    @GetMapping("/legal-acceptances")
    public java.util.List<Map<String, Object>> myLegalAcceptances(@AuthenticationPrincipal User user) {
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Non authentifié");
        return legalConsent.listFor(user);
    }

    @Operation(summary = "Demander un code de vérification par e-mail")
    @PostMapping("/request-otp")
    public AuthDtos.Message requestOtp(@Valid @RequestBody AuthDtos.RequestOtp body, HttpServletRequest req) {
        authService.requestOtp(body.email(), body.purpose(), ClientInfo.from(req));
        return new AuthDtos.Message("Si l'adresse est valide, un code vient d'être envoyé.");
    }

    @Operation(summary = "Valider l'inscription avec un code de vérification")
    @PostMapping("/verify-register-otp")
    public ResponseEntity<AuthResponse> verifyRegister(@Valid @RequestBody AuthDtos.VerifyRegisterOtp body,
                                                       HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.verifyRegister(body, ClientInfo.from(req)), req, res);
    }

    @Operation(summary = "Valider l'inscription courte avec un code de vérification")
    @PostMapping("/register/verify")
    public ResponseEntity<AuthResponse> verifyRegistration(@Valid @RequestBody AuthDtos.RegisterAccount body,
                                                           HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.verifyRegistration(body, ClientInfo.from(req)), req, res);
    }

    @Operation(summary = "Se connecter avec un code de vérification")
    @PostMapping("/verify-login-otp")
    public ResponseEntity<AuthResponse> verifyLoginOtp(@Valid @RequestBody AuthDtos.VerifyLoginOtp body,
                                                       HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.verifyLoginOtp(body, ClientInfo.from(req)), req, res);
    }

    @Operation(summary = "Connexion par e-mail et mot de passe")
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody AuthDtos.PasswordLogin body,
                                              HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.loginPassword(body, ClientInfo.from(req)), req, res);
    }

    @Operation(summary = "Google")
    @PostMapping("/google")
    public ResponseEntity<AuthResponse> google(@Valid @RequestBody AuthDtos.GoogleLogin body,
                                               HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.google(body, ClientInfo.from(req)), req, res);
    }

    // ---- double authentification à la connexion ----

    @Operation(summary = "Mfa verify")
    @PostMapping("/mfa/verify")
    public ResponseEntity<AuthResponse> mfaVerify(@Valid @RequestBody AuthDtos.MfaVerify body,
                                                  HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.mfaVerify(body, ClientInfo.from(req)), req, res);
    }

    @Operation(summary = "Enroll start")
    @PostMapping("/mfa/enroll/start")
    public Map<String, Object> enrollStart(@Valid @RequestBody AuthDtos.MfaEnrollStart body) {
        return authService.enrollStart(body);
    }

    @Operation(summary = "Enroll finish")
    @PostMapping("/mfa/enroll/finish")
    public ResponseEntity<AuthResponse> enrollFinish(@Valid @RequestBody AuthDtos.MfaEnrollFinish body,
                                                     HttpServletRequest req, HttpServletResponse res) {
        return respond(authService.enrollFinish(body, ClientInfo.from(req)), req, res);
    }

    // ---- passkeys (connexion & inscription guidée) ----

    @Operation(summary = "Passkey status")
    @PostMapping("/passkey/status")
    public Map<String, Object> passkeyStatus(@RequestBody(required = false) AuthDtos.PasskeyStatusRequest body, HttpServletRequest req) {
        String email = body != null ? body.email() : null;
        return authService.passkeyCheck(email, ClientInfo.from(req));
    }

    @Operation(summary = "Passkey options")
    @PostMapping("/passkey/login/options")
    public Map<String, Object> passkeyOptions(@RequestBody(required = false) AuthDtos.PasskeyLoginOptionsRequest body, HttpServletRequest req) {
        String email = body != null ? body.email() : null;
        return authService.passkeyLoginOptions(email, ClientInfo.from(req));
    }

    @Operation(summary = "Passkey finish")
    @PostMapping("/passkey/login/finish")
    public ResponseEntity<AuthResponse> passkeyFinish(@Valid @RequestBody AuthDtos.PasskeyFinish body,
                                                      HttpServletRequest req, HttpServletResponse res) {
        if (body.credential() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Passkey manquante");
        return respond(authService.passkeyLoginFinish(body.requestId(), body.credential().toString(), ClientInfo.from(req)), req, res);
    }

    @Operation(summary = "Passkey enroll options")
    @PostMapping("/passkey/enroll/options")
    public Map<String, Object> passkeyEnrollOptions(@Valid @RequestBody AuthDtos.PasskeyEnrollStart body, HttpServletRequest req) {
        return authService.passkeyEnrollStart(body.email(), body.password(), ClientInfo.from(req));
    }

    @Operation(summary = "Passkey enroll finish")
    @PostMapping("/passkey/enroll/finish")
    public ResponseEntity<AuthResponse> passkeyEnrollFinish(@Valid @RequestBody AuthDtos.PasskeyEnrollFinish body,
                                                            HttpServletRequest req, HttpServletResponse res) {
        if (body.credential() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Passkey manquante");
        return respond(authService.passkeyEnrollFinish(body.email(), body.requestId(), body.credential().toString(), body.name(), ClientInfo.from(req)), req, res);
    }

    /** Lien d'accès envoyé à un expert partenaire : ouvre une session sans mot de passe. */
    @Operation(summary = "Expert link")
    @PostMapping("/expert-link")
    public ResponseEntity<AuthResponse> expertLink(@RequestBody Map<String, Object> body,
                                                   HttpServletRequest req, HttpServletResponse res) {
        Object token = body == null ? null : body.get("token");
        return respond(authService.expertLink(token == null ? null : String.valueOf(token), ClientInfo.from(req)), req, res);
    }

    // ---- session ----

    /** Renouvelle le jeton d'accès avec le cookie HttpOnly ; le jeton de rafraîchissement est renouvelé (rotation). */
    @Operation(summary = "Renouveler le jeton d'accès")
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest req, HttpServletResponse res) {
        cookies.assertCsrf(req);
        String token = cookies.read(req);
        if (token == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expirée. Reconnectez-vous.");
        try {
            return respond(authService.refresh(token, ClientInfo.from(req)), req, res);
        } catch (ResponseStatusException e) {
            cookies.clear(res, req);
            throw e;
        }
    }

    @Operation(summary = "Déconnexion et révocation de la session")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest req, HttpServletResponse res) {
        cookies.assertCsrf(req);
        String token = cookies.read(req);
        if (token != null && sessions.revokeByRefreshToken(token, "LOGOUT")) {
            audit.record("LOGOUT", null, null, "SESSION", null, true, null);
        }
        cookies.clear(res, req);
        return ResponseEntity.noContent().build();
    }

    // ---- mot de passe oublié ----

    @Operation(summary = "Demander un lien de réinitialisation du mot de passe")
    @PostMapping("/forgot-password")
    public AuthDtos.Message forgot(@Valid @RequestBody AuthDtos.ForgotPassword body, HttpServletRequest req) {
        passwordReset.request(body.email(), ClientInfo.from(req));
        return new AuthDtos.Message(PasswordResetService.GENERIC);
    }

    @Operation(summary = "Définir un nouveau mot de passe avec le lien reçu")
    @PostMapping("/reset-password")
    public AuthDtos.Message reset(@Valid @RequestBody AuthDtos.ResetPassword body, HttpServletRequest req) {
        passwordReset.reset(body.token(), body.newPassword(), ClientInfo.from(req));
        return new AuthDtos.Message("Mot de passe modifié. Vous pouvez vous connecter.");
    }

    // ---- profil ----

    @Operation(summary = "Compléter le profil après inscription")
    @PostMapping("/complete-profile")
    public AuthResponse completeProfile(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.CompleteProfile body) {
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Non authentifié");
        return authService.completeProfile(user, body);
    }

    @Operation(summary = "Définir le mot de passe du compte")
    @PostMapping("/set-password")
    public AuthResponse setPassword(@AuthenticationPrincipal User user, @Valid @RequestBody AuthDtos.SetPassword body) {
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Non authentifié");
        return authService.setPassword(user, body.password());
    }
}
