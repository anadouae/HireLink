package ma.ensat.hirelink.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import ma.ensat.hirelink.model.Role;

import java.util.List;

public class AuthDtos {

    public record RequestOtp(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 16) String purpose
    ) {}

    public record VerifyRegisterOtp(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 12) String code,
            Role role,
            @Size(max = 160) String fullName,
            @Size(max = 120) String company,
            @Size(max = 40) String companyIce,
            @Size(max = 40) String phone,
            @Size(max = 80) String city,
            @Size(max = 160) String school,
            @Size(max = 40) String educationLevel,
            @Size(max = 40) String workMode,
            @Size(max = 120) String contracts,
            @Size(max = 400) String metier,
            @Size(max = 120) String jobTitle,
            @Size(max = 64) String acceptTermsVersion,
            @Size(max = 64) String acceptPrivacyVersion
    ) {}

    /**
     * Inscription par e-mail seul : rôle choisi, e-mail, code reçu et accords. Le mot de passe est choisi
     * juste après la vérification du code ; aucun champ professionnel n'est demandé ici.
     */
    public record RegisterAccount(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 12) String code,
            Role role,
            @Size(max = 64) String acceptTermsVersion,
            @Size(max = 64) String acceptPrivacyVersion
    ) {}

    public record CompleteProfile(
            Role role,
            @Size(max = 160) String fullName,
            @Size(max = 80) String firstName,
            @Size(max = 80) String lastName,
            @Size(max = 40) String phone,
            @Size(max = 80) String phoneCountry,
            @Size(max = 80) String city,
            @Size(max = 80) String nationality,
            @Size(max = 12) String birthDate,
            @Size(max = 160) String school,
            @Size(max = 40) String educationLevel,
            @Size(max = 40) String workMode,
            @Size(max = 120) String contracts,
            @Size(max = 400) String metier,
            @Size(max = 120) String jobTitle,
            @Size(max = 120) String company,
            @Size(max = 40) String companyIce,
            @Size(max = 200) String password,
            @Size(max = 64) String acceptTermsVersion,
            @Size(max = 64) String acceptPrivacyVersion,
            /** Compte expert (rôle FORMATEUR) : packs proposés, façons d'accompagner, présentation, lien. */
            @Size(max = 10) List<@Size(max = 20) String> expertDomains,
            @Size(max = 10) List<@Size(max = 20) String> expertMethods,
            @Size(max = 1500) String expertBio,
            @Size(max = 300) String expertProfileUrl,
            /** Engagement expert : ne pas annuler une séance réservée, être payé à la fin du pack. */
            Boolean expertCommitment
    ) {}

    public record VerifyLoginOtp(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 12) String code
    ) {}

    public record PasswordLogin(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 200) String password
    ) {}

    public record SetPassword(
            @NotBlank @Size(max = 200) String password
    ) {}

    public record GoogleLogin(
            @Size(max = 4096) String idToken,
            @Size(max = 160) String devEmail,
            @Size(max = 160) String devName,
            Role role,
            @Size(max = 40) String companyIce,
            @Size(max = 120) String company,
            @Size(max = 64) String acceptTermsVersion,
            @Size(max = 64) String acceptPrivacyVersion
    ) {}

    public record ForgotPassword(
            @NotBlank @Email @Size(max = 160) String email
    ) {}

    public record ResetPassword(
            @NotBlank @Size(max = 128) String token,
            @NotBlank @Size(max = 200) String newPassword
    ) {}

    public record MfaVerify(@NotBlank @Size(max = 2048) String mfaToken, @NotBlank @Size(max = 32) String code) {}

    public record MfaEnrollStart(@NotBlank @Size(max = 2048) String enrollToken) {}

    public record MfaEnrollFinish(@NotBlank @Size(max = 2048) String enrollToken, @NotBlank @Size(max = 12) String code) {}

    /** Confirmation d'identité avant une action sensible : mot de passe (ou code e-mail) et, si activé, code TOTP. */
    public record Reauth(
            @Size(max = 200) String currentPassword,
            @Size(max = 32) String mfaCode,
            @Size(max = 12) String otp
    ) {}

    public record ChangePassword(
            @Size(max = 200) String currentPassword,
            @Size(max = 32) String mfaCode,
            @Size(max = 12) String otp,
            @NotBlank @Size(max = 200) String newPassword,
            @NotBlank @Size(max = 200) String confirmPassword
    ) {}

    public record MfaCode(
            @Size(max = 200) String currentPassword,
            @NotBlank @Size(max = 32) String code,
            @Size(max = 12) String otp
    ) {}

    public record PasskeyRegisterStart(
            @Size(max = 200) String currentPassword,
            @Size(max = 32) String mfaCode,
            @Size(max = 12) String otp
    ) {}

    public record PasskeyFinish(@NotBlank @Size(max = 64) String requestId, JsonNode credential, @Size(max = 80) String name) {}

    public record PasskeyEnrollStart(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {}

    public record PasskeyEnrollFinish(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 64) String requestId, JsonNode credential, @Size(max = 80) String name) {}

    public record PasskeyStatusRequest(@Size(max = 254) String email) {}

    public record PasskeyLoginOptionsRequest(@Size(max = 254) String email) {}

    public record Message(String message) {}
}
