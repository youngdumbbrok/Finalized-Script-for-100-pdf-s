package PDFautomation.pdfdownload.util;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates downloaded PDFs by extracting and verifying account numbers from PDF headers.
 * Logs validation results for audit and debugging purposes.
 */
public class PDFValidator {

    /**
     * Post-process validation: Validates all PDFs in a directory after download completes.
     * Extracts account number from PDF header and compares with filename.
     * 
     * @param pdfDirectory Directory containing downloaded PDFs
     * @param siteName Site name for logging context
     * @return ValidationReport with summary of results
     */
    public static ValidationReport validateAllPDFsInDirectory(Path pdfDirectory, String siteName) {
        ValidationReport report = new ValidationReport(siteName);
        File dir = pdfDirectory.toFile();
        
        if (!dir.exists() || !dir.isDirectory()) {
            SimpleLogger.log("[PDF_VALIDATION] Directory not found: " + pdfDirectory);
            return report;
        }
        
        File[] pdfFiles = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".pdf"));
        if (pdfFiles == null || pdfFiles.length == 0) {
            SimpleLogger.log("[PDF_VALIDATION] No PDF files found in: " + pdfDirectory);
            return report;
        }
        
        SimpleLogger.log("[PDF_VALIDATION] Starting validation of " + pdfFiles.length + " PDFs in " + siteName);
        
        for (File pdfFile : pdfFiles) {
            String accountFromFilename = extractAccountNumberFromFilename(pdfFile.getName());
            if (accountFromFilename == null) {
                String reason = "Could not extract account from filename: " + pdfFile.getName();
                SimpleLogger.log("[PDF_VALIDATION_SKIP] " + siteName + " | " + reason);
                report.addSkipped(pdfFile.getName(), reason);
                continue;
            }
            
            boolean isValid = validatePDFContent(pdfFile, accountFromFilename, siteName);
            if (isValid) {
                report.addSuccess(pdfFile.getName());
            } else {
                report.addFailure(pdfFile.getName(), accountFromFilename);
            }
        }
        
        report.printSummary();
        return report;
    }

    /**
     * Extract account number from PDF filename.
     * Expected format: AccountNumber_LastName_FirstName.pdf
     * Account number is at the BEGINNING of the filename.
     */
    private static String extractAccountNumberFromFilename(String filename) {
        try {
            // Remove .pdf extension
            String nameWithoutExt = filename.replaceFirst("\\.pdf$", "");
            
            // Split by underscore: [AccountNumber, LastName, FirstName]
            String[] parts = nameWithoutExt.split("_");
            if (parts.length >= 3) {
                // First part should be account number
                String accountPart = parts[0];
                String cleaned = accountPart.replaceAll("[^0-9]", "");
                if (!cleaned.isEmpty() && cleaned.matches("\\d+")) {
                    return cleaned;
                }
            }
            
            // Fallback: Try to extract first number from filename
            String firstNumber = nameWithoutExt.split("_")[0].replaceAll("[^0-9]", "");
            if (!firstNumber.isEmpty() && firstNumber.matches("\\d+")) {
                return firstNumber;
            }
        } catch (Exception e) {
            SimpleLogger.log("[PDF_VALIDATION_ERROR] Failed to extract account from filename: " + filename + " | " + e.getMessage());
        }
        return null;
    }

    /**
     * Validate PDF content matches expected account number
     */
    private static boolean validatePDFContent(File pdfFile, String expectedAccountNumber, String siteName) {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            if (document.getNumberOfPages() == 0) {
                SimpleLogger.log("[PDF_VALIDATION_FAIL] " + siteName + " | " + pdfFile.getName() + " | PDF has no pages");
                return false;
            }

            // Extract text from first page with position sorting to get header first
            // Only extract enough text to find the header (first ~200 chars should contain it)
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            stripper.setSortByPosition(true);  // Sort by position to get header text first
            String firstPageText = stripper.getText(document);

            if (firstPageText == null || firstPageText.trim().isEmpty()) {
                SimpleLogger.log("[PDF_VALIDATION_WARN] " + siteName + " | " + pdfFile.getName() + " | PDF appears blank");
                return false;
            }

            // Performance optimization: Only search in first 300 characters for the header
            // Header format: LASTNAME, FIRSTNAME (ACCOUNT) - DOB:... is always at the very top
            String headerText = firstPageText.length() > 300 ? firstPageText.substring(0, 300) : firstPageText;
            
            // Extract account number from PDF header
            String extractedAccount = extractAccountNumberFromPDFHeader(headerText, expectedAccountNumber);

            if (extractedAccount == null) {
                SimpleLogger.log("[PDF_VALIDATION_FAIL] " + siteName + " | " + pdfFile.getName() + " | Could not find account in PDF header");
                return false;
            }

            // Exact match validation
            if (!extractedAccount.equals(expectedAccountNumber)) {
                SimpleLogger.log("[PDF_VALIDATION_FAIL] " + siteName + " | " + pdfFile.getName() 
                    + " | Expected: " + expectedAccountNumber + " | Found: " + extractedAccount + " | MISMATCH");
                return false;
            }

            // Success
            SimpleLogger.log("[PDF_VALIDATION_SUCCESS] " + siteName + " | " + pdfFile.getName() + " | Account: " + expectedAccountNumber);
            return true;

        } catch (IOException e) {
            SimpleLogger.log("[PDF_VALIDATION_ERROR] " + siteName + " | " + pdfFile.getName() + " | Exception: " + e.getMessage());
            return false;
        }
    }

    /**
     * Extract account number from PDF header text
     */
    private static String extractAccountNumberFromPDFHeader(String pdfText, String expectedAccount) {
        if (pdfText == null || pdfText.trim().isEmpty()) {
            return null;
        }

        // PRIORITY Strategy 1: Look for "LASTNAME, FIRSTNAME (ACCOUNT)" pattern
        // This matches: JACOBSEN, CAROLYN (5) or SMITH, JOHN (1234)
        String[] namePatterns = {
            "([A-Z]+),\\s*([A-Z]+)\\s*\\(\\s*(\\d+)\\s*\\)",  // LASTNAME, FIRSTNAME (123)
            "([A-Z][A-Za-z]+),\\s*([A-Z][A-Za-z]+)\\s*\\(\\s*(\\d+)\\s*\\)",  // Mixed case
            "\\(\\s*(\\d+)\\s*\\)",  // Just (123) anywhere
        };
        
        for (String pattern : namePatterns) {
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(pdfText);
            if (m.find()) {
                String extractedNumber;
                if (pattern.contains("LASTNAME")) {
                    // Pattern with name - account is in group 3
                    extractedNumber = m.group(3).trim().replaceAll("[^0-9]", "");
                } else {
                    // Just parentheses pattern - account is in group 1
                    extractedNumber = m.group(1).trim().replaceAll("[^0-9]", "");
                }
                if (!extractedNumber.isEmpty()) {
                    return extractedNumber;
                }
            }
        }

        // Strategy 2: Look for "Account User Number:" pattern
        String[] accountFieldPatterns = {
            "Account User Number:\\s*(\\d+)",
            "Account\\s+User\\s+Number:\\s*(\\d+)",
            "AccountUserNumber:\\s*(\\d+)",
            "Account Number:\\s*(\\d+)",
            "Account:\\s*(\\d+)",
            "User Number:\\s*(\\d+)",
            "Member:\\s*(\\d+)",
            "ID:\\s*(\\d+)"
        };

        for (String pattern : accountFieldPatterns) {
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.regex.Matcher m = p.matcher(pdfText);
            if (m.find()) {
                String extractedNumber = m.group(1).trim().replaceAll("[^0-9]", "");
                if (!extractedNumber.isEmpty()) {
                    return extractedNumber;
                }
            }
        }

        // Strategy 3: Look for expected account in first 300 characters (header area)
        String header = pdfText.length() > 300 ? pdfText.substring(0, 300) : pdfText;
        if (header.contains(expectedAccount)) {
            return expectedAccount;
        }

        return null;
    }

    /**
     * Validation report to track success/failure
     */
    public static class ValidationReport {
        private final String siteName;
        private final List<String> successful = new ArrayList<>();
        private final List<String> failed = new ArrayList<>();
        private final List<String> skipped = new ArrayList<>();

        public ValidationReport(String siteName) {
            this.siteName = siteName;
        }

        public void addSuccess(String filename) {
            successful.add(filename);
        }

        public void addFailure(String filename, String expectedAccount) {
            failed.add(filename + " (Expected: " + expectedAccount + ")");
        }

        public void addSkipped(String filename, String reason) {
            skipped.add(filename + " (" + reason + ")");
        }

        public void printSummary() {
            SimpleLogger.log("========================================");
            SimpleLogger.log("[PDF_VALIDATION_SUMMARY] " + siteName);
            SimpleLogger.log("  Total PDFs: " + (successful.size() + failed.size() + skipped.size()));
            SimpleLogger.log("  ✓ Validated: " + successful.size());
            SimpleLogger.log("  ✗ Failed: " + failed.size());
            SimpleLogger.log("  ⊘ Skipped: " + skipped.size());
            
            if (!failed.isEmpty()) {
                SimpleLogger.log("  Failed PDFs:");
                for (String fail : failed) {
                    SimpleLogger.log("    - " + fail);
                }
            }
            SimpleLogger.log("========================================");
        }

        public int getSuccessCount() { return successful.size(); }
        public int getFailureCount() { return failed.size(); }
        public int getSkippedCount() { return skipped.size(); }
    }
}
