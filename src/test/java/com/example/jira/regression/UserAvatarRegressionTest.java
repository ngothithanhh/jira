package com.example.jira.regression;

import com.example.jira.dto.account.AvatarRequests;
import com.example.jira.entity.*;
import com.example.jira.enums.*;
import com.example.jira.repository.*;
import com.example.jira.security.*;
import com.example.jira.service.AuditLogService;
import com.example.jira.service.impl.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserAvatarRegressionTest {
    @Mock UserRepository users; @Mock UserAvatarRepository avatars; @Mock ProjectMemberRepository members; @Mock ProjectRepository projects;
    @Mock GlobalSecurity global; @Mock ProjectSecurity security; @Mock EntityManager entityManager; @Mock AvatarImageCodec codec; @Mock AuditLogService audit;
    @InjectMocks UserAvatarService service;
    User actor;
    @BeforeEach void setup(){
        actor=Fixtures.user(1);lenient().when(global.currentUserId()).thenReturn(1);lenient().when(users.findByIdForUpdate(1)).thenReturn(Optional.of(actor));
        lenient().when(users.existsById(1)).thenReturn(true);lenient().when(codec.normalize(anyString())).thenReturn("YWJj");
    }
    UserAvatar row(long version,String value){var row=new UserAvatar();row.setUserId(1);row.setVersion(version);row.setAvatarBase64(value);return row;}
    @Test void noAvatarIsInitialsWithVersionZero(){var response=service.read(1,null);assertThat(response.avatarBase64()).isNull();assertThat(response.version()).isZero();verifyNoInteractions(members,projects);}
    @Test void strangerWithoutProjectCannotProbeAvatar(){assertThatThrownBy(()->service.read(2,null)).isInstanceOf(AccessDeniedException.class);verifyNoInteractions(avatars);verify(users,never()).existsById(2);}
    @Test void unrelatedTargetInVisibleProjectIsStillForbidden(){assertThatThrownBy(()->service.read(2,8)).isInstanceOf(AccessDeniedException.class);verify(security).requirePermission(8,PermissionName.VIEW_PROJECT);verifyNoInteractions(avatars);}
    @Test void projectMemberCanReadScopedAvatar(){when(members.findByProject_ProjectIdAndUser_UserId(8,2)).thenReturn(Optional.of(new ProjectMember()));when(users.existsById(2)).thenReturn(true);assertThat(service.read(2,8).userId()).isEqualTo(2);verify(security).requirePermission(8,PermissionName.VIEW_PROJECT);}
    @Test void firstSaveUsesOnlyActorAndStartsVersionOne(){var response=service.save(new AvatarRequests.Save("data:image/jpeg;base64,YQ==",0L));assertThat(response.userId()).isEqualTo(1);assertThat(response.version()).isEqualTo(1);verify(avatars).save(argThat(r->r.getUserId()==1&&r.getVersion()==1&&r.getAvatarBase64().equals("YWJj")));verify(users,never()).findByIdForUpdate(2);assertThat(actor.getAuthVersion()).isZero();verify(audit).logAction("UPDATE_AVATAR",EntityType.USER,1,"Cập nhật ảnh đại diện");}
    @Test void oldVersionCannotOverwriteSavedImage(){when(avatars.findById(1)).thenReturn(Optional.of(row(3,"b2xk")));status(()->service.save(new AvatarRequests.Save("data:image/jpeg;base64,YQ==",2L)),409);verify(avatars,never()).save(any());verifyNoInteractions(audit);}
    @Test void replaySameCanonicalImageIsNoOp(){when(avatars.findById(1)).thenReturn(Optional.of(row(2,"YWJj")));assertThat(service.save(new AvatarRequests.Save("data:image/jpeg;base64,YWJj",2L)).version()).isEqualTo(2);verify(avatars,never()).save(any());verifyNoInteractions(audit);}
    @Test void clearRetainsRowAndIncrementsVersion(){var row=row(7,"YWJj");when(avatars.findById(1)).thenReturn(Optional.of(row));service.clear(7L);assertThat(row.getAvatarBase64()).isNull();assertThat(row.getVersion()).isEqualTo(8);verify(avatars).save(row);verify(avatars,never()).delete(any());verify(audit).logAction("REMOVE_AVATAR",EntityType.USER,1,"Gỡ ảnh đại diện");}
    @Test void staleClearAndAbaCannotRestoreOldDraft(){when(avatars.findById(1)).thenReturn(Optional.of(row(8,null)));status(()->service.clear(7L),409);status(()->service.save(new AvatarRequests.Save("data:image/jpeg;base64,YQ==",7L)),409);verify(avatars,never()).save(any());}
    @Test void clearAbsentAvatarDoesNotCreateOrAudit(){service.clear(0L);verify(avatars,never()).save(any());verifyNoInteractions(audit);}
    @Test void disabledUserAfterWaitingForLockCannotSave(){actor.setEnabled(false);status(()->service.save(new AvatarRequests.Save("data:image/jpeg;base64,YQ==",0L)),401);verifyNoInteractions(avatars,audit);}
    @Test void invalidVersionStopsBeforeImageOrUserLock(){status(()->service.clear(-1L),400);status(()->service.save(new AvatarRequests.Save("x",null)),400);verifyNoInteractions(users,codec,avatars);}
    @Test void counterCannotOverflowJavaScriptSafeInteger(){when(avatars.findById(1)).thenReturn(Optional.of(row(AvatarRequests.MAX_VERSION,"b2xk")));status(()->service.save(new AvatarRequests.Save("data:image/jpeg;base64,YQ==",AvatarRequests.MAX_VERSION)),409);verify(avatars,never()).save(any());}
    void status(Runnable action,int code){assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(code));}
}
