package io.malicki.bankingsystem.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.malicki.bankingsystem.api.dto.TransferRequest;
import io.malicki.bankingsystem.domain.transfer.Transfer;
import io.malicki.bankingsystem.domain.transfer.TransferService;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.AutoConfigureJsonTesters;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TransferController.class)
@AutoConfigureJsonTesters
class TransferControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TransferService transferService;

    private TransferRequest validRequest;

    @BeforeEach
    void setUp() {
        validRequest = new TransferRequest();
        validRequest.setFromAccountNumber("PL00111122223333");
        validRequest.setToAccountNumber("PL00444455556666");
        validRequest.setAmount(new BigDecimal("100.00"));
        validRequest.setDescription("Test");
    }

    @Test
    void createTransfer_validRequest_returns201WithBody() throws Exception {
        Transfer created = new Transfer();
        created.setTransferId("transfer-1");
        created.setFromAccountNumber("PL00111122223333");
        created.setToAccountNumber("PL00444455556666");
        created.setAmount(new BigDecimal("100.00"));
        created.setDescription("Test");
        created.setStatus(TransferStatus.PENDING);
        created.setCreatedAt(Instant.parse("2025-01-01T00:00:00Z"));
        when(transferService.createTransfer(any(TransferRequest.class))).thenReturn(created);

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transferId").value("transfer-1"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amount").value(100.00));
    }

    @Test
    void createTransfer_missingFromAccount_returns400() throws Exception {
        validRequest.setFromAccountNumber(null);

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTransfer_missingToAccount_returns400() throws Exception {
        validRequest.setToAccountNumber(null);

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTransfer_blankFromAccount_returns400() throws Exception {
        validRequest.setFromAccountNumber("   ");

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTransfer_nullAmount_returns400() throws Exception {
        validRequest.setAmount(null);

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTransfer_zeroAmount_returns400() throws Exception {
        validRequest.setAmount(BigDecimal.ZERO);

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTransfer_negativeAmount_returns400() throws Exception {
        validRequest.setAmount(new BigDecimal("-10.00"));

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest)))
                .andExpect(status().isBadRequest());
    }
}
