# TECH-95: Remove double IBAN normalisation

IBANs are already cleaned up when the file is read, so Iban.isValid does not need to
normalise them again. Remove the extra call.
