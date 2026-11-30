package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.service.CandidateCareerService;
import ma.ensat.hirelink.service.CandidateProgressService;
import ma.ensat.hirelink.service.CompanyVerificationService;
import ma.ensat.hirelink.service.CvImportCommitService;
import ma.ensat.hirelink.service.CvImportDraftService;
import ma.ensat.hirelink.service.CvImportRollbackService;
import ma.ensat.hirelink.service.CvQualityService;
import ma.ensat.hirelink.service.CvStorage;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.SkillCatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class MeControllerCvDownloadTest {

    private MeController controller(CvStorage cvStorage) {
        return new MeController(
                mock(UserRepository.class),
                mock(CompanyVerificationService.class),
                mock(OrganizationService.class),
                cvStorage,
                mock(SkillCatalogService.class),
                mock(CandidateCareerService.class),
                mock(CvQualityService.class),
                mock(CvImportDraftService.class),
                mock(CvImportCommitService.class),
                mock(CvImportRollbackService.class),
                mock(CandidateProgressService.class),
                mock(ma.ensat.hirelink.service.CandidateCvLibraryService.class)
        );
    }

    @Test
    void downloadCvRefusesNonCandidateRoles() {
        CvStorage cvStorage = mock(CvStorage.class);
        MeController controller = controller(cvStorage);

        User recruiter = new User();
        recruiter.setRole(Role.RECRUTEUR);
        recruiter.setCvStorageName("profiles/x.pdf");
        ResponseStatusException exRecruiter = assertThrows(ResponseStatusException.class,
                () -> controller.downloadCv(recruiter));
        assertEquals(HttpStatus.FORBIDDEN, exRecruiter.getStatusCode());

        User admin = new User();
        admin.setRole(Role.ADMINISTRATEUR);
        admin.setCvStorageName("profiles/x.pdf");
        ResponseStatusException exAdmin = assertThrows(ResponseStatusException.class,
                () -> controller.downloadCv(admin));
        assertEquals(HttpStatus.FORBIDDEN, exAdmin.getStatusCode());

        verifyNoInteractions(cvStorage);
    }
}
