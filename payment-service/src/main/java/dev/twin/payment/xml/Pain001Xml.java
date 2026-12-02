package dev.twin.payment.xml;

import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlText;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The subset of a pain.001.001.09 file that the service reads, mirroring the XML structure one record per element.
 * Unknown elements are ignored by the parser. The rules never use these records directly: {@link Pain001Parser} maps
 * them to the flat records in {@code dev.twin.payment.domain}.
 */
public final class Pain001Xml {

    private Pain001Xml() {}

    @JacksonXmlRootElement(localName = "Document")
    public record Document(
            @JacksonXmlProperty(localName = "CstmrCdtTrfInitn")
            Initiation initiation) {}

    public record Initiation(
            @JacksonXmlProperty(localName = "GrpHdr") GroupHeader groupHeader,

            @JacksonXmlProperty(localName = "PmtInf") @JacksonXmlElementWrapper(useWrapping = false)
            List<PaymentInformation> paymentInformation) {}

    public record GroupHeader(
            @JacksonXmlProperty(localName = "MsgId") String messageId,
            @JacksonXmlProperty(localName = "CreDtTm") String creationDateTime,
            @JacksonXmlProperty(localName = "NbOfTxs") String numberOfTransactions,
            @JacksonXmlProperty(localName = "CtrlSum") BigDecimal controlSum) {}

    public record PaymentInformation(
            @JacksonXmlProperty(localName = "PmtInfId") String paymentInformationId,
            @JacksonXmlProperty(localName = "PmtTpInf") PaymentType paymentType,
            @JacksonXmlProperty(localName = "ReqdExctnDt") DateChoice requestedExecutionDate,
            @JacksonXmlProperty(localName = "Dbtr") Party debtor,
            @JacksonXmlProperty(localName = "DbtrAcct") Account debtorAccount,
            @JacksonXmlProperty(localName = "DbtrAgt") Agent debtorAgent,

            @JacksonXmlProperty(localName = "CdtTrfTxInf") @JacksonXmlElementWrapper(useWrapping = false)
            List<CreditTransfer> transfers) {}

    public record PaymentType(
            @JacksonXmlProperty(localName = "InstrPrty") String instructionPriority) {}

    public record DateChoice(
            @JacksonXmlProperty(localName = "Dt") LocalDate date) {}

    public record CreditTransfer(
            @JacksonXmlProperty(localName = "PmtId") PaymentId paymentId,
            @JacksonXmlProperty(localName = "Amt") Amount amount,
            @JacksonXmlProperty(localName = "CdtrAgt") Agent creditorAgent,
            @JacksonXmlProperty(localName = "Cdtr") Party creditor,
            @JacksonXmlProperty(localName = "CdtrAcct") Account creditorAccount,
            @JacksonXmlProperty(localName = "RmtInf") Remittance remittance) {}

    public record PaymentId(
            @JacksonXmlProperty(localName = "EndToEndId") String endToEndId) {}

    public record Amount(
            @JacksonXmlProperty(localName = "InstdAmt") InstructedAmount instructedAmount) {}

    /**
     * {@code <InstdAmt Ccy="EUR">100.00</InstdAmt>}: the currency is an attribute, the amount is the element's text.
     * This is a class rather than a record because Jackson cannot pass XML text to a record constructor.
     */
    public static final class InstructedAmount {
        @JacksonXmlProperty(isAttribute = true, localName = "Ccy")
        public String currency;

        @JacksonXmlText
        public BigDecimal value;
    }

    public record Party(
            @JacksonXmlProperty(localName = "Nm") String name) {}

    public record Account(
            @JacksonXmlProperty(localName = "Id") AccountId id) {}

    public record AccountId(
            @JacksonXmlProperty(localName = "IBAN") String iban) {}

    public record Agent(
            @JacksonXmlProperty(localName = "FinInstnId") FinancialInstitution financialInstitution) {}

    public record FinancialInstitution(
            @JacksonXmlProperty(localName = "BICFI") String bic) {}

    public record Remittance(
            @JacksonXmlProperty(localName = "Ustrd") String unstructured) {}
}
