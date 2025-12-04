package PDFautomation.pdfdownload;

import java.nio.file.Path;
import java.nio.file.Paths;
import PDFautomation.pdfdownload.util.PDFValidator;

/**
 * Standalone test to validate PDF content extraction for account 5
 */
public class TestPDFValidation {
    
    public static void main(String[] args) throws Exception {
        System.out.println("========== PDF VALIDATION TEST ==========");
        System.out.println("This test will check what text is extracted from PDFs");
        System.out.println("Looking for PDFs in C:\\PDF-Download_Sample\\SWI\\");
        System.out.println("==========================================\n");
        
        // Test with one PDF directory - no separate log file
        Path swiDir = Paths.get("C:", "PDF-Download_Sample", "SWI");
        
        System.out.println("Validating PDFs in: " + swiDir);
        PDFValidator.ValidationReport report = PDFValidator.validateAllPDFsInDirectory(swiDir, "SWI_TEST");
        
        System.out.println("\n========== RESULTS ==========");
        System.out.println("Validated: " + report.getSuccessCount());
        System.out.println("Failed: " + report.getFailureCount());
        System.out.println("Skipped: " + report.getSkippedCount());
        System.out.println("=============================");
    }
}
