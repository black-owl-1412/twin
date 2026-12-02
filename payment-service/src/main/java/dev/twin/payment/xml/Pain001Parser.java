package dev.twin.payment.xml;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.twin.payment.domain.PaymentBatch;
import dev.twin.payment.domain.PaymentFile;
import dev.twin.payment.domain.Transfer;
import dev.twin.payment.xml.Pain001Xml.Account;
import dev.twin.payment.xml.Pain001Xml.AccountId;
import dev.twin.payment.xml.Pain001Xml.Agent;
import dev.twin.payment.xml.Pain001Xml.CreditTransfer;
import dev.twin.payment.xml.Pain001Xml.FinancialInstitution;
import dev.twin.payment.xml.Pain001Xml.Party;
import dev.twin.payment.xml.Pain001Xml.PaymentInformation;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Reads a pain.001 file into the domain records.
 *
 * <p>Only structural problems are rejected here (not XML, or a required element is missing), because without them
 * there is nothing to report on. Business problems such as a bad IBAN are left to the validators, so they can be
 * reported per transaction with an ISO reason code.
 */
@Component
public class Pain001Parser {

    private final XmlMapper xmlMapper = XmlMapper.builder()
            .addModule(new JavaTimeModule())
            // pain.001 has many optional elements we don't use; ignoring them keeps the records small.
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .build();

    public PaymentFile parse(byte[] xml) {
        Pain001Xml.Document document;
        try {
            document = xmlMapper.readValue(xml, Pain001Xml.Document.class);
        } catch (IOException e) {
            throw new InvalidPain001Exception("not a readable pain.001 file: " + firstLine(e.getMessage()));
        }
        var initiation = require(document.initiation(), "CstmrCdtTrfInitn");
        var header = require(initiation.groupHeader(), "GrpHdr");
        require(header.messageId(), "GrpHdr/MsgId");
        if (initiation.paymentInformation() == null
                || initiation.paymentInformation().isEmpty()) {
            throw new InvalidPain001Exception("missing PmtInf");
        }
        List<PaymentBatch> batches =
                initiation.paymentInformation().stream().map(this::toBatch).toList();
        return new PaymentFile(header.messageId(), header.numberOfTransactions(), header.controlSum(), batches);
    }

    private PaymentBatch toBatch(PaymentInformation info) {
        var date = require(info.requestedExecutionDate(), "PmtInf/ReqdExctnDt");
        if (info.transfers() == null || info.transfers().isEmpty()) {
            throw new InvalidPain001Exception("missing CdtTrfTxInf in PmtInf " + info.paymentInformationId());
        }
        boolean urgent =
                info.paymentType() != null && "HIGH".equals(info.paymentType().instructionPriority());
        return new PaymentBatch(
                info.paymentInformationId(),
                require(date.date(), "PmtInf/ReqdExctnDt/Dt"),
                urgent,
                name(info.debtor()),
                iban(info.debtorAccount()),
                bic(info.debtorAgent()),
                info.transfers().stream().map(this::toTransfer).toList());
    }

    private Transfer toTransfer(CreditTransfer tx) {
        var amount = require(tx.amount() == null ? null : tx.amount().instructedAmount(), "CdtTrfTxInf/Amt/InstdAmt");
        return new Transfer(
                tx.paymentId() == null ? null : tx.paymentId().endToEndId(),
                require(amount.value, "InstdAmt value"),
                require(amount.currency, "InstdAmt/@Ccy"),
                name(tx.creditor()),
                iban(tx.creditorAccount()),
                bic(tx.creditorAgent()),
                tx.remittance() == null ? null : tx.remittance().unstructured());
    }

    private static String iban(Account account) {
        return Optional.ofNullable(account)
                .map(Account::id)
                .map(AccountId::iban)
                .orElse(null);
    }

    private static String bic(Agent agent) {
        return Optional.ofNullable(agent)
                .map(Agent::financialInstitution)
                .map(FinancialInstitution::bic)
                .orElse(null);
    }

    private static String name(Party party) {
        return party == null ? null : party.name();
    }

    private static <T> T require(T value, String element) {
        if (value == null) {
            throw new InvalidPain001Exception("missing " + element);
        }
        return value;
    }

    private static String firstLine(String message) {
        return message == null ? "" : message.lines().findFirst().orElse("");
    }
}
