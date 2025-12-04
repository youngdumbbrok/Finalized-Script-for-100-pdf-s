package PDFautomation.pdfdownload;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import PDFautomation.pdfdownload.pages.AdvancedSearchPage;
import PDFautomation.pdfdownload.pages.CarePlanPage;
import PDFautomation.pdfdownload.util.DeliveryIndexExcel;
import PDFautomation.pdfdownload.util.SimpleLogger;
import PDFautomation.pdfdownload.util.PDFValidator;
import io.github.bonigarcia.wdm.WebDriverManager;

public class PDFautomation {
    private static final String DEFAULT_EXCEL = "downloads/CDW - Care Plan Work.xlsx";
    private static final int REQUIRED_PDFS_PER_SITE = 100;  // Testing with 100 PDFs per site (300 total)
    private static final int ACCOUNT_COLUMN_INDEX = 1; // Column B
    private static final int LAST_NAME_COLUMN_INDEX = 2;
    private static final int FIRST_NAME_COLUMN_INDEX = 3;
    private static final int ACCOUNT_START_ROW = 3; // zero-based (row 4)
    private static final int WORKER_COUNT = 5;  // Reduced from 20 to prevent overwhelming the system
    private static final int BATCH_SIZE = 20;   // Process 20 accounts per batch for efficiency
    private static final Path DOWNLOAD_ROOT = Paths.get("D:", "PDF_Download");

    public static void main(String[] args) throws Exception {
        String excelPath = args.length > 0 ? args[0] : DEFAULT_EXCEL;
        Files.createDirectories(DOWNLOAD_ROOT);
        WebDriverManager.chromedriver().setup();

        // Initialize logger
        String logFilePath = DOWNLOAD_ROOT.resolve("pdfautomation_" + System.currentTimeMillis() + ".log").toString();
        SimpleLogger.init(logFilePath);
        SimpleLogger.log("========== PDF AUTOMATION RUN STARTED ==========");
        SimpleLogger.log("Input Excel: " + excelPath);
        SimpleLogger.log("Download Root: " + DOWNLOAD_ROOT);
        SimpleLogger.log("Worker Count: " + WORKER_COUNT + ", Batch Size: " + BATCH_SIZE);

        List<SiteBatch> sites = new ArrayList<>();
        sites.add(new SiteBatch("IPO", "https://ippne.truchart.com/truchart_app/Home.jsp", "CDWadmin1", "CDWadmin1", "IPO"));
        sites.add(new SiteBatch("PCI", "https://ippci.truchart.com/truchart_app/index.jsp", "CDWadmin5", "CDWadmin5", "PCI"));
        sites.add(new SiteBatch("SWI", "https://ippia.truchart.com/truchart_app/index.jsp", "CDWadmin3", "CDWadmin3", "SWI"));

        // Prepare delivery index Excel
        Path deliveryIndexPath = DOWNLOAD_ROOT.resolve("DeliveryIndex.xlsx");
        List<String> siteNames = sites.stream().map(s -> s.name).toList();
        DeliveryIndexExcel deliveryIndex = new DeliveryIndexExcel(deliveryIndexPath, siteNames);

        for (SiteBatch site : sites) {
            System.out.println("===== Starting site: " + site.name + " (" + site.url + ") =====");
            SimpleLogger.log("===== Starting site: " + site.name + " =====");

            List<AccountInfo> accounts = readAccountInfos(
                    excelPath,
                    site.sheet,
                    ACCOUNT_START_ROW,
                    ACCOUNT_COLUMN_INDEX,
                    LAST_NAME_COLUMN_INDEX,
                    FIRST_NAME_COLUMN_INDEX,
                    REQUIRED_PDFS_PER_SITE);

            if (accounts.isEmpty()) {
                System.out.println("[" + site.name + "] No rows found in sheet '" + site.sheet + "'. Skipping site.");
                continue;
            }

            if (accounts.size() < REQUIRED_PDFS_PER_SITE) {
                SimpleLogger.log("[" + site.name + "] INFO: Processing " + accounts.size() + " accounts from Excel");
            }

            Path siteDir = DOWNLOAD_ROOT.resolve(site.name);
            Files.createDirectories(siteDir);
            long runStartMillis = System.currentTimeMillis();
            System.out.println("[" + site.name + "] Download target: " + siteDir);
            System.out.println("[" + site.name + "] Processing " + accounts.size() + " accounts in batches of " + BATCH_SIZE);
            SimpleLogger.log("[" + site.name + "] ========== PHASE 1: DOWNLOAD ==========");
            SimpleLogger.log("[" + site.name + "] Processing " + accounts.size() + " accounts in batches of " + BATCH_SIZE);

            // === PHASE 1: DOWNLOAD ONLY - No Excel operations ===
            List<AccountResult> results = new ArrayList<>();
            int totalAccounts = accounts.size();

            for (int batchStart = 0; batchStart < totalAccounts; batchStart += BATCH_SIZE) {
                int batchEnd = Math.min(batchStart + BATCH_SIZE, totalAccounts);
                List<AccountInfo> batch = accounts.subList(batchStart, batchEnd);

                System.out.printf("[%s] Processing batch %d-%d of %d%n", 
                    site.name, batchStart + 1, batchEnd, totalAccounts);

                // Process current batch with worker pool
                List<List<AccountInfo>> workerBuckets = distributeAccounts(batch);
                ExecutorService pool = Executors.newFixedThreadPool(WORKER_COUNT);
                List<Future<WorkerResult>> futures = new ArrayList<>();

                // Submit batch tasks to workers
                for (int workerId = 0; workerId < workerBuckets.size(); workerId++) {
                    List<AccountInfo> bucket = workerBuckets.get(workerId);
                    if (!bucket.isEmpty()) {
                        futures.add(pool.submit(new WorkerTask(workerId, site, bucket, siteDir)));
                    }
                }

                // Wait for batch completion
                for (Future<WorkerResult> future : futures) {
                    try {
                        WorkerResult workerResult = future.get();
                        results.addAll(workerResult.accountResults());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        pool.shutdownNow();
                        throw new RuntimeException("Batch processing interrupted");
                    } catch (ExecutionException e) {
                        Throwable cause = e.getCause();
                        System.err.println("Worker crashed in batch: " + (cause == null ? e.getMessage() : cause.getMessage()));
                    }
                }

                pool.shutdown();

                // Add delay between batches to prevent server overload
                if (batchEnd < totalAccounts) {
                    System.out.printf("[%s] Batch completed. Waiting before next batch...%n", site.name);
                    Thread.sleep(2000); // 2 second delay for stability with large batches
                }
            }

            summarizeSite(site, siteDir, results, runStartMillis);

            // === PHASE 2: RETRY FAILED DOWNLOADS ONLY - Still no Excel operations ===
            List<AccountInfo> failedAccounts = results.stream()
                .filter(r -> !r.isSuccess())
                .map(AccountResult::account)
                .collect(Collectors.toList());
            SimpleLogger.log("[" + site.name + "] ========== PHASE 2: RETRY ==========");
            SimpleLogger.log("[" + site.name + "] PHASE 1 SUMMARY: Attempted=" + results.size() + ", Success=" + results.stream().filter(AccountResult::isSuccess).count() + ", Failed=" + failedAccounts.size());
            if (!failedAccounts.isEmpty()) {
                SimpleLogger.log("[" + site.name + "] Failed accounts: " + failedAccounts.stream().map(a -> a.accountNumber()).collect(Collectors.joining(", ")));
            }
            int retryCount = 0;
            while (!failedAccounts.isEmpty() && retryCount < 2) {
                System.out.printf("[%s] Retrying %d failed PDFs (attempt %d)...%n", site.name, failedAccounts.size(), retryCount + 1);
                List<AccountResult> retryResults = new ArrayList<>();
                ExecutorService retryPool = Executors.newFixedThreadPool(WORKER_COUNT);
                List<Future<WorkerResult>> retryFutures = new ArrayList<>();
                List<List<AccountInfo>> retryBuckets = distributeAccounts(failedAccounts);
                for (int workerId = 0; workerId < retryBuckets.size(); workerId++) {
                    List<AccountInfo> bucket = retryBuckets.get(workerId);
                    if (!bucket.isEmpty()) {
                        retryFutures.add(retryPool.submit(new WorkerTask(workerId, site, bucket, siteDir)));
                    }
                }
                for (Future<WorkerResult> future : retryFutures) {
                    try {
                        WorkerResult workerResult = future.get();
                        retryResults.addAll(workerResult.accountResults());
                    } catch (Exception e) {
                        System.err.println("Retry worker crashed: " + e.getMessage());
                    }
                }
                retryPool.shutdown();
                failedAccounts = retryResults.stream()
                    .filter(r -> !r.isSuccess())
                    .map(AccountResult::account)
                    .collect(Collectors.toList());
                retryCount++;
            }

            // === PHASE 3: UPDATE EXCEL ONLY - After all downloads and retries complete ===
            System.out.println("[" + site.name + "] PHASE 3: Scanning folder and updating Excel...");
            SimpleLogger.log("[" + site.name + "] ========== PHASE 3: EXCEL UPDATE & RECONCILIATION ==========");
            if (!failedAccounts.isEmpty()) {
                SimpleLogger.log("[" + site.name + "] PHASE 2 SUMMARY: Still failed after retries: " + failedAccounts.stream().map(a -> a.accountNumber()).collect(Collectors.joining(", ")));
            } else {
                SimpleLogger.log("[" + site.name + "] PHASE 2 SUMMARY: All retries successful");
            }
            List<Path> pdfFiles;
            try (Stream<Path> stream = Files.list(siteDir)) {
                pdfFiles = stream.filter(p -> p.toString().toLowerCase().endsWith(".pdf"))
                    .sorted((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()))
                    .toList();
            }
            
            System.out.println("[" + site.name + "] Found " + pdfFiles.size() + " PDF files in folder order. Updating Excel...");
            SimpleLogger.log("[" + site.name + "] Folder scan: Found " + pdfFiles.size() + " PDF files");
            // Only log the first PDF per account, matching folder order
            java.util.Set<String> loggedAccounts = new java.util.HashSet<>();
            for (Path pdf : pdfFiles) {
                String fname = pdf.getFileName().toString();
                String account = fname.split("_")[0];
                if (loggedAccounts.contains(account)) {
                    SimpleLogger.log("[" + site.name + "] Skipping duplicate account: " + account);
                    continue;
                }
                AccountInfo info = accounts.stream().filter(a -> a.accountNumber().equals(account)).findFirst().orElse(null);
                if (info != null) {
                    deliveryIndex.addEntry(site.name, info.accountNumber(), info.firstName(), info.lastName(), pdf.toString());
                    SimpleLogger.log("[" + site.name + "] Excel entry " + (loggedAccounts.size() + 1) + ": " + account + " (" + info.lastName() + ", " + info.firstName() + ")");
                    loggedAccounts.add(account);
                }
            }
            SimpleLogger.log("[" + site.name + "] Excel entries added: " + loggedAccounts.size());
            
            // ========== PHASE 3 RECONCILIATION CHECK ==========
            List<String> expectedAccounts = accounts.stream()
                .map(AccountInfo::accountNumber)
                .collect(Collectors.toList());
            List<String> missingFromExcel = expectedAccounts.stream()
                .filter(acc -> !loggedAccounts.contains(acc))
                .collect(Collectors.toList());
            
            SimpleLogger.log("[" + site.name + "] ========== RECONCILIATION REPORT ==========");
            SimpleLogger.log("[" + site.name + "] Expected accounts: " + expectedAccounts.size());
            SimpleLogger.log("[" + site.name + "] Excel entries added: " + loggedAccounts.size());
            SimpleLogger.log("[" + site.name + "] Downloaded PDFs in folder: " + pdfFiles.size());
            
            if (missingFromExcel.isEmpty()) {
                SimpleLogger.log("[" + site.name + "] ✓ RECONCILIATION PASSED: All accounts accounted for");
            } else {
                SimpleLogger.log("[" + site.name + "] ✗ RECONCILIATION FAILED: Missing " + missingFromExcel.size() + " accounts");
                SimpleLogger.log("[" + site.name + "] Missing accounts: " + missingFromExcel.stream().collect(Collectors.joining(", ")));
                System.out.println("[" + site.name + "] WARNING: Missing accounts detected! Check log file.");
            }
            
            // ========== PHASE 4: PDF CONTENT VALIDATION ==========
            SimpleLogger.log("[" + site.name + "] ========== PHASE 4: PDF CONTENT VALIDATION ==========");
            System.out.println("[" + site.name + "] PHASE 4: Validating PDF content against filenames...");
            PDFValidator.ValidationReport validationReport = 
                PDFValidator.validateAllPDFsInDirectory(siteDir, site.name);
            SimpleLogger.log("[" + site.name + "] PDF Validation: Success=" + validationReport.getSuccessCount() 
                + ", Failed=" + validationReport.getFailureCount() 
                + ", Skipped=" + validationReport.getSkippedCount());
            
            System.out.println("===== Completed site: " + site.name + " =====\n");
        }
        deliveryIndex.save();
        deliveryIndex.close();
        System.out.println("All site batches processed successfully.");
        SimpleLogger.log("========== PDF AUTOMATION RUN COMPLETED ==========");
        SimpleLogger.close();
    }

    private static List<List<AccountInfo>> distributeAccounts(List<AccountInfo> accounts) {
        List<List<AccountInfo>> buckets = new ArrayList<>();
        for (int i = 0; i < WORKER_COUNT; i++) {
            buckets.add(new ArrayList<>());
        }
        for (int i = 0; i < accounts.size(); i++) {
            buckets.get(i % WORKER_COUNT).add(accounts.get(i));
        }
        return buckets;
    }

    private static List<AccountInfo> readAccountInfos(
            String excelPath,
            String sheetName,
            int startRowIndex,
            int accountCol,
            int lastNameCol,
            int firstNameCol,
            int maxCount) throws IOException {

        List<AccountInfo> list = new ArrayList<>();
        try (FileInputStream fis = new FileInputStream(excelPath);
             Workbook workbook = WorkbookFactory.create(fis)) {

            Sheet sheet = findSheet(workbook, sheetName);
            if (sheet == null) {
                throw new RuntimeException("Sheet '" + sheetName + "' not found");
            }

            DataFormatter formatter = new DataFormatter();
            for (int rowIndex = startRowIndex; rowIndex <= sheet.getLastRowNum() && list.size() < maxCount; rowIndex++) {
                Row row = sheet.getRow(rowIndex);
                if (row == null) {
                    continue;
                }

                String account = formatCell(row, accountCol, formatter);
                if (account == null) {
                    continue;
                }

                String lastName = formatCell(row, lastNameCol, formatter);
                String firstName = formatCell(row, firstNameCol, formatter);
                list.add(new AccountInfo(account, lastName, firstName));
            }
        }
        return list;
    }

    private static String formatCell(Row row, int colIndex, DataFormatter formatter) {
        Cell cell = row.getCell(colIndex);
        if (cell == null) {
            return "";
        }
        String value = formatter.formatCellValue(cell).trim();
        if (value.isEmpty()) {
            return "";
        }
        if (value.endsWith(".0")) {
            value = value.substring(0, value.length() - 2);
        }
        return value;
    }

    private static Sheet findSheet(Workbook workbook, String sheetName) {
        Sheet exact = workbook.getSheet(sheetName);
        if (exact != null) {
            return exact;
        }
        String normalized = sheetName == null ? "" : sheetName.trim();
        for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
            Sheet candidate = workbook.getSheetAt(i);
            if (candidate.getSheetName().trim().equalsIgnoreCase(normalized)) {
                return candidate;
            }
        }
        return null;
    }

    private static WebDriver createDriver(Path downloadDir) throws IOException {
        Files.createDirectories(downloadDir);
        ChromeOptions options = new ChromeOptions();
        Map<String, Object> prefs = Map.of(
                "plugins.always_open_pdf_externally", true,
                "download.prompt_for_download", false,
                "download.default_directory", downloadDir.toString()
        );
        options.setExperimentalOption("prefs", prefs);
        return new ChromeDriver(options);
    }

    private static void login(WebDriver driver, WebDriverWait wait, SiteBatch site) {
        driver.get(site.url);
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("tru_username")))
                .sendKeys(site.user);
        driver.findElement(By.id("j_password")).sendKeys(site.pass);
        wait.until(ExpectedConditions.elementToBeClickable(
                By.xpath("//form[@name='login']//button[.//span[normalize-space()='Login']]")))
                .click();
    }

    private static void summarizeSite(SiteBatch site, Path siteDir, List<AccountResult> results, long runStartMillis) throws IOException {
        long successCount = results.stream().filter(AccountResult::isSuccess).count();
        long failureCount = results.size() - successCount;

        System.out.println("[" + site.name + "] Accounts attempted: " + results.size());
        System.out.println("[" + site.name + "] Success: " + successCount + ", Failures: " + failureCount);

        if (failureCount > 0) {
            System.out.println("[" + site.name + "] Failure details:");
            results.stream()
                    .filter(r -> !r.isSuccess())
                    .forEach(r -> System.out.println("    " + r.account().displayLabel() + " (W" + r.workerId() + "): " + r.message()));
        }

        List<AccountResult> missingFiles = results.stream()
                .filter(AccountResult::isSuccess)
                .filter(r -> r.pdfPath() == null || !Files.exists(r.pdfPath()))
                .collect(Collectors.toList());

        if (!missingFiles.isEmpty()) {
            System.out.println("[" + site.name + "] WARNING: Missing files detected:");
            missingFiles.forEach(r -> System.out.println("    " + r.account().displayLabel() + " expected at " + r.pdfPath()));
        }

        long pdfCount = countNewPdfFiles(siteDir, runStartMillis);
        SimpleLogger.log("[" + site.name + "] PDFs created in this run: " + pdfCount);
        if (pdfCount < results.size()) {
            System.out.println("[" + site.name + "] WARNING: Expected " + results.size() + " PDFs but detected " + pdfCount + " since run start.");
            SimpleLogger.log("[" + site.name + "] WARNING: Expected " + results.size() + " PDFs but detected " + pdfCount);
        } else {
            System.out.println("[" + site.name + "] Verified " + pdfCount + " PDFs created in this run.");
        }
    }

    private static long countNewPdfFiles(Path siteDir, long runStartMillis) throws IOException {
        try (Stream<Path> stream = Files.walk(siteDir, FileVisitOption.FOLLOW_LINKS)) {
            return stream
                    .filter(p -> Files.isRegularFile(p) && p.toString().toLowerCase().endsWith(".pdf"))
                    .filter(p -> {
                        try {
                            return Files.getLastModifiedTime(p).toMillis() >= runStartMillis;
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .count();
        }
    }

    private static Path moveDownloadedPdf(Path downloaded, Path siteDir, AccountInfo account) throws IOException {
        if (downloaded == null || !Files.exists(downloaded)) {
            throw new IOException("Downloaded file not found for " + account.displayLabel());
        }
        String baseName = sanitizeFilename(account.accountNumber()
                + "_" + account.lastName()
                + "_" + account.firstName());
        Path target = siteDir.resolve(baseName + ".pdf");
        int counter = 1;
        while (Files.exists(target)) {
            target = siteDir.resolve(baseName + "_" + counter + ".pdf");
            counter++;
        }
        Files.move(downloaded, target);
        return target;
    }

    private static String sanitizeFilename(String value) {
        if (value == null) {
            return "unknown";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return normalized.replaceAll("[^a-zA-Z0-9-_\\.]", "_");
    }

    private static void deleteTempDirectory(Path tempDir) {
        if (tempDir == null) {
            return;
        }
        try (Stream<Path> stream = Files.walk(tempDir)) {
            stream.sorted((a, b) -> b.compareTo(a))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignore) {
                        }
                    });
        } catch (IOException ignore) {
        }
    }

    private static class WorkerTask implements Callable<WorkerResult> {
        private final int workerId;
        private final SiteBatch site;
        private final List<AccountInfo> jobs;
        private final Path siteDir;

        WorkerTask(int workerId, SiteBatch site, List<AccountInfo> jobs, Path siteDir) {
            this.workerId = workerId;
            this.site = site;
            this.jobs = jobs;
            this.siteDir = siteDir;
        }

        @Override
        public WorkerResult call() throws Exception {
            if (jobs.isEmpty()) {
                return new WorkerResult(workerId, List.of());
            }
            Path tempDir = Files.createTempDirectory("pdf_worker_" + workerId + "_");
            List<AccountResult> outcomes = new ArrayList<>();
            
            try {
                // Process each account with a fresh browser session
                for (AccountInfo account : jobs) {
                    WebDriver driver = null;
                    try {
                        // Create fresh driver for this account
                        driver = createDriver(tempDir);
                        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));
                        driver.manage().window().maximize();
                        
                        // Login fresh for this account
                        login(driver, wait, site);
                        
                        // Process the account
                        AdvancedSearchPage searchPage = new AdvancedSearchPage(driver, wait);
                        CarePlanPage carePlan = new CarePlanPage(driver, wait);
                        AccountResult result = processAccount(account, searchPage, carePlan, driver, tempDir);
                        outcomes.add(result);
                    } finally {
                        // Always quit driver after each PDF (fresh session per PDF)
                        if (driver != null) {
                            try {
                                driver.quit();
                            } catch (Exception ignore) {
                            }
                        }
                    }
                }
            } finally {
                deleteTempDirectory(tempDir);
            }
            return new WorkerResult(workerId, outcomes);
        }

        private AccountResult processAccount(AccountInfo account, AdvancedSearchPage searchPage,
                                             CarePlanPage carePlan, WebDriver driver, Path tempDir) {
            String tag = "[" + site.name + "/W" + workerId + "] ";
            System.out.println(tag + "Processing: " + account.displayLabel());
            try {
                searchPage.openAdvancedSearch();
                boolean opened = searchPage.searchAccountAndOpenFirstResult(account.accountNumber());
                if (!opened) {
                    SimpleLogger.log(tag + "FAIL: " + account.displayLabel() + " -> No search results");
                    return AccountResult.failure(account, workerId, "No search results");
                }
                Path downloaded = carePlan.generateIdtPdfAndDownload(tempDir);
                Path finalPath = moveDownloadedPdf(downloaded, siteDir, account);
                // No need to close dialogs - driver will be quit after this PDF
                System.out.println(tag + "SUCCESS: " + account.displayLabel());
                SimpleLogger.log(tag + "SUCCESS: " + account.displayLabel() + " -> " + finalPath.getFileName());
                return AccountResult.success(account, workerId, finalPath);
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                System.out.println(tag + "FAIL: " + account.displayLabel() + " -> " + message);
                SimpleLogger.log(tag + "FAIL: " + account.displayLabel() + " -> " + message);
                return AccountResult.failure(account, workerId, message);
            }
        }
    }

    private record WorkerResult(int workerId, List<AccountResult> accountResults) {}

    private record AccountResult(AccountInfo account, int workerId, boolean success, String message, Path pdfPath) {
        static AccountResult success(AccountInfo account, int workerId, Path pdfPath) {
            return new AccountResult(account, workerId, true, "Downloaded " + pdfPath.getFileName(), pdfPath);
        }

        static AccountResult failure(AccountInfo account, int workerId, String message) {
            return new AccountResult(account, workerId, false, message, null);
        }

        boolean isSuccess() {
            return success;
        }
    }

    private record AccountInfo(String accountNumber, String lastName, String firstName) {
        String displayLabel() {
            return accountNumber + " / " + (lastName == null ? "" : lastName) + ", " + (firstName == null ? "" : firstName);
        }
    }

    private static class SiteBatch {
        private final String name;
        private final String url;
        private final String user;
        private final String pass;
        private final String sheet;

        private SiteBatch(String name, String url, String user, String pass, String sheet) {
            this.name = name;
            this.url = url;
            this.user = user;
            this.pass = pass;
            this.sheet = sheet;
        }
    }
}
