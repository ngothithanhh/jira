package com.example.jira.regression;

import com.example.jira.controller.UserAvatarController;
import com.example.jira.dto.account.AvatarRequests;
import com.example.jira.exception.GlobalExceptionHandler;
import com.example.jira.service.impl.UserAvatarService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

class UserAvatarControllerRegressionTest {
    UserAvatarService service;MockMvc mvc;
    @BeforeEach void setup(){service=mock(UserAvatarService.class);mvc=MockMvcBuilders.standaloneSetup(new UserAvatarController(service,new ObjectMapper())).setControllerAdvice(new GlobalExceptionHandler()).build();}
    @Test void duplicateExtraFractionalAndTrailingJsonStopBeforeService()throws Exception{
        for(String body:new String[]{"{\"imageBase64\":\"x\",\"expectedVersion\":0,\"userId\":2}","{\"imageBase64\":\"x\",\"expectedVersion\":0,\"expectedVersion\":1}","{\"imageBase64\":\"x\",\"expectedVersion\":1.5}","{\"imageBase64\":\"x\",\"expectedVersion\":\"1\"}","{\"imageBase64\":\"x\",\"expectedVersion\":0}{}"})mvc.perform(put("/api/account/avatar").contentType("application/json").content(body)).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void actualBodySizeIsBoundedBeforeJson()throws Exception{mvc.perform(put("/api/account/avatar").contentType("application/json").content(" ".repeat(AvatarRequests.MAX_BODY_BYTES+1))).andExpect(status().isPayloadTooLarge());verifyNoInteractions(service);}
    @Test void databaseFailureIs503WithoutSqlOrAuthenticationFailure()throws Exception{
        when(service.save(any())).thenThrow(new org.springframework.orm.jpa.JpaSystemException(new RuntimeException("SQL private failure")));
        mvc.perform(put("/api/account/avatar").contentType("application/json").content("{\"imageBase64\":\"x\",\"expectedVersion\":0}"))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("SQL private"))));
    }
    @Test void transactionCannotStartIs503InsteadOf401()throws Exception{
        when(service.read(3,null)).thenThrow(new org.springframework.transaction.CannotCreateTransactionException("DB private failure"));
        mvc.perform(get("/api/users/3/avatar")).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("DB private"))));
    }
    @Test void readIsPrivateAndClearKeeps204()throws Exception{when(service.read(3,9)).thenReturn(new AvatarRequests.Response(3,null,0));mvc.perform(get("/api/users/3/avatar?projectId=9")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.avatarBase64").isEmpty());mvc.perform(delete("/api/account/avatar?expectedVersion=2")).andExpect(status().isNoContent());verify(service).clear(2L);}
}
