package PDFautomation.pdfdownload.pages;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;

public class AdvancedSearchPage {

    private final WebDriver driver;
    private final WebDriverWait wait;
    private static final Duration RESULTS_WAIT = Duration.ofSeconds(25);
    private static final int MAX_FIND_ATTEMPTS = 2;
    private static final By RESULTS_ROWS_SELECTOR = By.cssSelector(
            "table#patientSearchTablesorter tbody tr.patient-result-row, " +
            "table.tablesorter tbody tr.patient-result-row, " +
            "table.tablesorter tbody tr");
    private static final By[] NO_RESULTS_CANDIDATES = new By[] {
            By.xpath("//*[contains(translate(normalize-space(.),'NO RESULTS','no results'),'no results')]"),
            By.xpath("//*[contains(translate(normalize-space(.),'NO RECORDS','no records'),'no records')]"),
            By.xpath("//*[contains(translate(normalize-space(.),'0 RESULTS','0 results'),'0 results')]")
    };

    public AdvancedSearchPage(WebDriver driver, WebDriverWait wait) {
        this.driver = driver;
        this.wait = wait;
    }

    public void openAdvancedSearch() {
        // Open Advanced Participant Search modal (magnifier -> advanced)
        wait.until(ExpectedConditions.elementToBeClickable(By.id("single-search"))).click();
        WebElement advSearchBtn = wait.until(
                ExpectedConditions.presenceOfElementLocated(
                        By.xpath("//button[@title='Advanced Participant Search']")
                )
        );
        ((JavascriptExecutor) driver).executeScript("arguments[0].click();", advSearchBtn);
        // Wait for the modal container to appear
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("div.ui-dialog[role='dialog']")));
    }

    public boolean searchAccountAndOpenFirstResult(String accountNumber) throws Exception {
        // Switch to iframe via multiple selectors
        boolean switched = false;
        String[] iframeSelectors = new String[] {
                "iframe[id*='Advanced']",
                "iframe[id*='Search']",
                "div.ui-dialog iframe",
                "iframe.ui-dialog-content",
                "iframe"
        };

        for (String sel : iframeSelectors) {
            try {
                if ("iframe".equals(sel)) {
                    List<WebElement> frames = driver.findElements(By.cssSelector("div.ui-dialog[role='dialog'] iframe"));
                    if (frames != null && !frames.isEmpty()) {
                        driver.switchTo().frame(frames.get(0));
                        switched = true;
                        break;
                    }
                    List<WebElement> allFrames = driver.findElements(By.tagName("iframe"));
                    if (!allFrames.isEmpty()) {
                        driver.switchTo().frame(allFrames.get(0));
                        switched = true;
                        break;
                    }
                } else {
                    try {
                        wait.withTimeout(Duration.ofSeconds(5))
                            .until(ExpectedConditions.frameToBeAvailableAndSwitchToIt(By.cssSelector(sel)));
                        switched = true;
                        break;
                    } finally {
                        wait.withTimeout(Duration.ofSeconds(30));
                    }
                }
            } catch (Exception e) {
                // ignore and try next selector
            }
        }

        if (!switched) {
            System.out.println("Info: No iframe switch performed; proceeding in main DOM context.");
        }

        try {
            // Select Membership -> All
            By[] membershipCandidates = new By[] {
                    By.xpath("//form[@name='form_patientSearch']//select[@name='membershipstate']"),
                    By.name("membershipstate"),
                    By.xpath("//label[contains(normalize-space(.),'Membership')]/following::select[1]"),
                    By.cssSelector("div.ui-dialog select[name='membershipstate']"),
                    By.xpath("(//select)[position() < 10 and contains(@name,'membership')]")
            };

            WebElement selElem = null;
            for (By candidate : membershipCandidates) {
                try {
                    selElem = wait.until(ExpectedConditions.presenceOfElementLocated(candidate));
                    if (selElem != null) {
                        break;
                    }
                } catch (Exception ignored) {
                }
            }

            if (selElem == null) {
                throw new RuntimeException("Membership select not found with any candidate locator.");
            }

            System.out.println("[AdvancedSearch] Found membership dropdown, selecting 'All'...");
            ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'}); arguments[0].focus();", selElem);

            boolean selected = false;
            try {
                Select dropdown = new Select(selElem);
                dropdown.selectByVisibleText("All");
                selected = true;
                System.out.println("[AdvancedSearch] ✓ Selected 'All' in membership dropdown");
            } catch (Exception e) {
                try {
                    selElem.click();
                    WebElement opt = selElem.findElement(By.xpath(".//option[normalize-space()='All']"));
                    new Actions(driver).moveToElement(opt).click().perform();
                    selected = true;
                } catch (Exception ignore) {
                    // fall through
                }
            }

            if (!selected) {
                ((JavascriptExecutor) driver).executeScript(
                        "arguments[0].value = arguments[1]; arguments[0].dispatchEvent(new Event('change', { bubbles: true }));",
                        selElem, "All");
            }

            try { Thread.sleep(200); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }

            // Fill account
            By[] accountFieldCandidates = new By[] {
                    By.xpath("//form[@name='form_patientSearch']//input[@name='accountnumber']"),
                    By.name("accountnumber"),
                    By.xpath("//label[contains(normalize-space(.),'Acct')]/following::input[1]"),
                    By.cssSelector("input[name='accountnumber']"),
                    By.xpath("//input[@type='text' and contains(@name,'account')]")
            };

            WebElement accountField = null;
            for (By candidate : accountFieldCandidates) {
                try {
                    accountField = wait.until(ExpectedConditions.presenceOfElementLocated(candidate));
                    if (accountField != null) {
                        break;
                    }
                } catch (Exception ignored) {
                }
            }

            if (accountField == null) {
                throw new RuntimeException("Account number field not found with any candidate locator.");
            }

            // CRITICAL: Clear field multiple times to ensure previous value is removed
            accountField.clear();
            Thread.sleep(200);
            accountField.sendKeys(org.openqa.selenium.Keys.CONTROL + "a");
            accountField.sendKeys(org.openqa.selenium.Keys.DELETE);
            Thread.sleep(200);
            accountField.clear();
            Thread.sleep(200);
            
            // Now enter the new account number
            accountField.sendKeys(accountNumber);
            Thread.sleep(300);

            // Click Find with retry if grid is empty or slow
            By findButton = By.xpath("//button[normalize-space()='Find' or normalize-space()='Search'] | //button[@id='FindButton']");
            List<WebElement> rows = Collections.emptyList();
            for (int attempt = 1; attempt <= MAX_FIND_ATTEMPTS; attempt++) {
                WebElement findBtn = wait.until(ExpectedConditions.elementToBeClickable(findButton));
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", findBtn);
                
                // CRITICAL: Wait for table to refresh after Find click
                System.out.println("[AdvancedSearch] Waiting for table to refresh after Find click...");
                Thread.sleep(2000); // Allow table to clear old results and load new ones
                
                try {
                    rows = waitForResultRows(accountNumber);
                } catch (TimeoutException e) {
                    if (attempt == MAX_FIND_ATTEMPTS) {
                        throw e;
                    }
                    System.out.println("[AdvancedSearch] Timeout waiting for results for account " + accountNumber + ", retrying Find (" + (attempt + 1) + "/" + MAX_FIND_ATTEMPTS + ")");
                    continue;
                }

                if (rows == null) {
                    continue;
                }
                if (rows.isEmpty()) {
                    driver.switchTo().defaultContent();
                    return false;
                }
                break;
            }

            if (rows == null || rows.isEmpty()) {
                driver.switchTo().defaultContent();
                return false;
            }

            // ========== CRITICAL VALIDATION: Find exact account number match by increasing results per page ==========
            WebElement matchingRow = null;
            int[] resultsPerPageOptions = {20, 40, 60, 100}; // Try these values progressively
            int currentOptionIndex = 0;
            
            while (matchingRow == null && currentOptionIndex < resultsPerPageOptions.length) {
                int currentResultsPerPage = resultsPerPageOptions[currentOptionIndex];
                System.out.println("[AdvancedSearch] Searching for account " + accountNumber + " in " + rows.size() + " result rows (showing " + currentResultsPerPage + " per page)");
                
                for (int i = 0; i < rows.size(); i++) {
                    WebElement row = rows.get(i);
                    try {
                        // Extract account number from the first cell of this row
                        String rowAccountNumber = extractAccountNumberFromRow(row, accountNumber);
                        
                        if (rowAccountNumber != null) {
                            System.out.println("[AdvancedSearch] Row " + (i+1) + " contains account: " + rowAccountNumber);
                            
                            if (rowAccountNumber.equals(accountNumber)) {
                                matchingRow = row;
                                System.out.println("[AdvancedSearch] ✓ VALIDATED: Found exact match for account " + accountNumber + " at row " + (i+1) + " with " + currentResultsPerPage + " results per page");
                                break;
                            }
                        }
                    } catch (StaleElementReferenceException e) {
                        // Row became stale, skip it
                        System.out.println("[AdvancedSearch] Row " + (i+1) + " became stale, skipping");
                        continue;
                    }
                }
                
                // If not found and we have more dropdown options to try
                if (matchingRow == null && currentOptionIndex < resultsPerPageOptions.length - 1) {
                    currentOptionIndex++;
                    int nextResultsPerPage = resultsPerPageOptions[currentOptionIndex];
                    System.out.println("[AdvancedSearch] Account " + accountNumber + " not found, increasing results per page to " + nextResultsPerPage + "...");
                    
                    // Scroll to bottom to reveal the dropdown
                    scrollAndWaitForFooter();
                    
                    // Try to change the results per page dropdown
                    try {
                        changeResultsPerPage(nextResultsPerPage);
                        
                        // Wait for table to refresh and get new rows
                        System.out.println("[AdvancedSearch] Waiting for table to completely refresh after dropdown change...");
                        Thread.sleep(4000); // Increased wait for table to fully refresh
                        
                        // CRITICAL: Re-fetch rows to get fresh WebElement references
                        rows = driver.findElements(RESULTS_ROWS_SELECTOR);
                        rows = filterDisplayed(rows);
                        
                        if (rows == null || rows.isEmpty()) {
                            System.out.println("[AdvancedSearch] No rows after dropdown change, trying Next button...");
                            // Try Next button as fallback
                            if (tryNextButton()) {
                                Thread.sleep(2000);
                                rows = driver.findElements(RESULTS_ROWS_SELECTOR);
                                rows = filterDisplayed(rows);
                            }
                        }
                    } catch (Exception dropdownError) {
                        System.out.println("[AdvancedSearch] Dropdown approach failed: " + dropdownError.getMessage());
                        System.out.println("[AdvancedSearch] Trying Next button approach...");
                        
                        // Fallback to Next button
                        if (tryNextButton()) {
                            Thread.sleep(2000);
                            rows = driver.findElements(RESULTS_ROWS_SELECTOR);
                            rows = filterDisplayed(rows);
                        }
                    }
                    
                    if (rows == null || rows.isEmpty()) {
                        break;
                    }
                } else {
                    break; // Found the row or exhausted all options
                }
            }

            if (matchingRow == null) {
                System.out.println("[AdvancedSearch] ✗ VALIDATION FAILED: No exact match for account " + accountNumber + " after trying all results per page options");
                driver.switchTo().defaultContent();
                return false;
            }

            // Click the validated row
            try {
                ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView(true);", matchingRow);
                Thread.sleep(300); // Brief pause after scroll
                matchingRow.click();
            } catch (Exception e) {
                // Fallback: JavaScript click
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", matchingRow);
            }
            
            driver.switchTo().defaultContent();
            return true;
        } finally {
            try { driver.switchTo().defaultContent(); } catch (Exception ignore) {}
        }
    }

    private List<WebElement> waitForResultRows(String accountNumber) {
        WebDriverWait resultsWait = new WebDriverWait(driver, RESULTS_WAIT);
        return resultsWait.until(d -> {
            List<WebElement> rowCandidates = filterDisplayed(d.findElements(RESULTS_ROWS_SELECTOR));
            if (!rowCandidates.isEmpty()) {
                return rowCandidates;
            }
            if (hasNoResultsMessage()) {
                System.out.println("[AdvancedSearch] No grid results for account " + accountNumber);
                return Collections.emptyList();
            }
            return null;
        });
    }

    private List<WebElement> filterDisplayed(List<WebElement> elements) {
        List<WebElement> filtered = new ArrayList<>();
        for (WebElement el : elements) {
            try {
                if (el != null && el.isDisplayed()) {
                    filtered.add(el);
                }
            } catch (StaleElementReferenceException ignore) {
            }
        }
        return filtered;
    }

    /**
     * Extract account number from a search result row using multiple strategies.
     * Returns exact account number or null if not found.
     */
    private String extractAccountNumberFromRow(WebElement row, String expectedAccount) {
        // Strategy 1: Try to find account in first cell (most common)
        try {
            List<WebElement> cells = row.findElements(By.tagName("td"));
            if (!cells.isEmpty()) {
                // Try first few cells - account is usually in first or second column
                for (int i = 0; i < Math.min(3, cells.size()); i++) {
                    String cellText = cells.get(i).getText().trim();
                    if (!cellText.isEmpty()) {
                        // Clean up the text - remove any whitespace, dots, commas
                        String cleaned = cellText.replaceAll("[^0-9]", "");
                        if (!cleaned.isEmpty() && cleaned.matches("\\d+")) {
                            // Check if this looks like an account number (reasonable length)
                            if (cleaned.length() >= 1 && cleaned.length() <= 10) {
                                return cleaned;
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Strategy 1 failed, continue to strategy 2
        }

        // Strategy 2: Look for account attribute or data-account
        try {
            String dataAccount = row.getAttribute("data-account");
            if (dataAccount != null && !dataAccount.trim().isEmpty()) {
                String cleaned = dataAccount.trim().replaceAll("[^0-9]", "");
                if (!cleaned.isEmpty()) {
                    return cleaned;
                }
            }
        } catch (Exception e) {
            // Strategy 2 failed, continue
        }

        // Strategy 3: Search for the expected account number anywhere in row text
        try {
            String rowText = row.getText();
            if (rowText != null && !rowText.isEmpty()) {
                // Extract all numbers from the row
                String[] tokens = rowText.split("\\s+");
                for (String token : tokens) {
                    String cleanToken = token.replaceAll("[^0-9]", "");
                    if (!cleanToken.isEmpty() && cleanToken.matches("\\d+")) {
                        // If this token matches expected account, return it
                        if (cleanToken.equals(expectedAccount)) {
                            return expectedAccount;
                        }
                        // Otherwise, if it's the first numeric token and reasonable length, return it
                        if (cleanToken.length() >= 1 && cleanToken.length() <= 10) {
                            return cleanToken;
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Strategy 3 failed
        }

        // Strategy 4: Try to find input or span with account number
        try {
            List<WebElement> inputs = row.findElements(By.tagName("input"));
            for (WebElement input : inputs) {
                String value = input.getAttribute("value");
                if (value != null) {
                    String cleaned = value.replaceAll("[^0-9]", "");
                    if (!cleaned.isEmpty() && cleaned.matches("\\d+")) {
                        return cleaned;
                    }
                }
            }
        } catch (Exception e) {
            // Strategy 4 failed
        }

        return null; // Could not extract account number
    }

    /**
     * Scroll to bottom and wait for footer to verify scroll completed
     */
    private void scrollAndWaitForFooter() {
        try {
            System.out.println("[AdvancedSearch] Scrolling to bottom to reveal pagination controls...");
            
            // Multiple aggressive scroll strategies
            for (int i = 0; i < 3; i++) {
                // Strategy 1: Scroll iframe window to bottom
                ((JavascriptExecutor) driver).executeScript("window.scrollTo(0, document.body.scrollHeight);");
                Thread.sleep(300);
                
                // Strategy 2: Scroll document element
                ((JavascriptExecutor) driver).executeScript("document.documentElement.scrollTop = document.documentElement.scrollHeight;");
                Thread.sleep(300);
            }
            
            // Strategy 3: Find and scroll table wrapper/container
            By[] containerSelectors = new By[] {
                By.id("patientSearchTablesorter_wrapper"),
                By.cssSelector("div.dataTables_wrapper"),
                By.xpath("//div[@id='patientSearchTablesorter_wrapper']"),
                By.xpath("//div[contains(@class, 'dataTables_wrapper')]"),
                By.id("patientSearchTablesorter"),
                By.cssSelector("table.tablesorter")
            };
            
            for (By selector : containerSelectors) {
                try {
                    WebElement element = driver.findElement(selector);
                    if (element != null && element.isDisplayed()) {
                        // Scroll the element itself
                        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollTop = arguments[0].scrollHeight;", element);
                        Thread.sleep(300);
                        
                        // Scroll parent container
                        ((JavascriptExecutor) driver).executeScript(
                            "var el = arguments[0]; " +
                            "var parent = el.parentElement; " +
                            "while(parent) { " +
                            "  parent.scrollTop = parent.scrollHeight; " +
                            "  parent = parent.parentElement; " +
                            "}", 
                            element);
                        Thread.sleep(300);
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
            
            // Final scroll to ensure we're at the bottom
            ((JavascriptExecutor) driver).executeScript("window.scrollTo(0, Math.max(document.body.scrollHeight, document.documentElement.scrollHeight));");
            Thread.sleep(500);
            
            // Verify scroll by waiting for footer text to be visible
            By[] footerSelectors = new By[] {
                By.xpath("//*[contains(text(), '© Copyright 2001-2025, Meditur')]"),
                By.xpath("//*[contains(text(), 'Copyright') and contains(text(), 'Meditur')]"),
                By.xpath("//*[contains(text(), '© Copyright')]"),
                By.xpath("//div[@class='footer']"),
                By.xpath("//footer"),
                By.xpath("//div[contains(@class, 'footer')]"),
                By.xpath("//*[contains(@class, 'dataTables_info')]")
            };
            
            boolean footerFound = false;
            for (By footerSelector : footerSelectors) {
                try {
                    WebDriverWait shortWait = new WebDriverWait(driver, Duration.ofSeconds(5));
                    WebElement footer = shortWait.until(ExpectedConditions.visibilityOfElementLocated(footerSelector));
                    if (footer != null) {
                        System.out.println("[AdvancedSearch] ✓ Footer/pagination controls visible - scroll to bottom confirmed");
                        footerFound = true;
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
            
            if (!footerFound) {
                System.out.println("[AdvancedSearch] Warning: Footer not found, but scroll executed");
            }
            
            // Extra wait for any lazy-loaded elements
            Thread.sleep(1000);
            
        } catch (Exception e) {
            System.out.println("[AdvancedSearch] Scroll error: " + e.getMessage());
        }
    }
    
    /**
     * Change the results per page dropdown to show more results
     */
    private void changeResultsPerPage(int resultsPerPage) {
        try {
            System.out.println("[AdvancedSearch] Attempting to change results per page to " + resultsPerPage + "...");
            
            // Extended selectors for the results per page dropdown (from screenshots)
            By[] dropdownSelectors = new By[] {
                // Direct selectors
                By.name("patientSearchTablesorter_length"),
                By.id("patientSearchTablesorter_length"),
                By.xpath("//select[@name='patientSearchTablesorter_length']"),
                By.xpath("//select[@id='patientSearchTablesorter_length']"),
                
                // Parent div selectors
                By.xpath("//div[@id='patientSearchTablesorter_length']//select"),
                By.xpath("//div[@class='dataTables_length']//select"),
                By.xpath("//div[contains(@class, 'dataTables_length')]//select"),
                
                // Label-based selectors
                By.xpath("//label[contains(text(), 'Show')]//select"),
                By.xpath("//label[contains(text(), 'entries')]//select"),
                By.xpath("//label//select[option[@value='20']]"),
                
                // Generic selectors
                By.xpath("//select[contains(@name, 'length')]"),
                By.cssSelector("select[name*='length']"),
                By.xpath("//select[option[@value='20'] and option[@value='40']]"),
                By.xpath("//select[option[text()='20']]"),
                
                // Wrapper-based selectors
                By.xpath("//div[@id='patientSearchTablesorter_wrapper']//select"),
                By.xpath("//div[contains(@class, 'dataTables_wrapper')]//select"),
                
                // Bottom area selectors
                By.xpath("//div[contains(@class, 'dataTables_info')]/preceding-sibling::div//select"),
                By.xpath("//div[contains(@class, 'dataTables_info')]/..//select")
            };
            
            WebElement dropdown = null;
            String foundSelector = "";
            
            // First pass: Try to find with explicit wait
            for (By selector : dropdownSelectors) {
                try {
                    WebDriverWait shortWait = new WebDriverWait(driver, Duration.ofSeconds(3));
                    dropdown = shortWait.until(ExpectedConditions.presenceOfElementLocated(selector));
                    if (dropdown != null && dropdown.isDisplayed()) {
                        foundSelector = selector.toString();
                        System.out.println("[AdvancedSearch] Found results per page dropdown with: " + foundSelector);
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
            
            // Second pass: Try without waiting if first pass failed
            if (dropdown == null) {
                for (By selector : dropdownSelectors) {
                    try {
                        List<WebElement> elements = driver.findElements(selector);
                        if (!elements.isEmpty()) {
                            dropdown = elements.get(0);
                            if (dropdown != null && dropdown.isDisplayed()) {
                                foundSelector = selector.toString();
                                System.out.println("[AdvancedSearch] Found dropdown on second pass: " + foundSelector);
                                break;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            
            if (dropdown == null) {
                // Debug: List all select elements found
                System.out.println("[AdvancedSearch] DEBUG: Dropdown not found. Looking for all select elements...");
                List<WebElement> allSelects = driver.findElements(By.tagName("select"));
                System.out.println("[AdvancedSearch] Found " + allSelects.size() + " select elements total");
                for (int i = 0; i < allSelects.size(); i++) {
                    WebElement sel = allSelects.get(i);
                    try {
                        System.out.println("[AdvancedSearch] Select " + (i+1) + ": name='" + sel.getAttribute("name") + 
                                         "' id='" + sel.getAttribute("id") + "' visible=" + sel.isDisplayed());
                    } catch (Exception e) {
                        System.out.println("[AdvancedSearch] Select " + (i+1) + ": Could not get attributes");
                    }
                }
                
                // Try Next button as fallback
                System.out.println("[AdvancedSearch] Dropdown not accessible, trying Next button approach as fallback...");
                return; // Exit and let caller handle pagination via Next button
            }
            
            // Scroll dropdown into view with multiple methods
            try {
                ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center', behavior: 'smooth'});", dropdown);
                Thread.sleep(500);
            } catch (Exception e) {
                ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView(true);", dropdown);
                Thread.sleep(500);
            }
            
            // Highlight dropdown for debugging
            try {
                ((JavascriptExecutor) driver).executeScript(
                    "arguments[0].style.border='3px solid red'; arguments[0].style.backgroundColor='yellow';", dropdown);
                Thread.sleep(500);
            } catch (Exception ignored) {
            }
            
            // Try to select the value with multiple strategies
            boolean selected = false;
            
            // Strategy 1: Selenium Select class
            try {
                Select select = new Select(dropdown);
                select.selectByVisibleText(String.valueOf(resultsPerPage));
                selected = true;
                System.out.println("[AdvancedSearch] ✓ Selected " + resultsPerPage + " results per page using Select.selectByVisibleText");
            } catch (Exception e) {
                System.out.println("[AdvancedSearch] Select.selectByVisibleText failed: " + e.getMessage());
            }
            
            // Strategy 2: Select by value
            if (!selected) {
                try {
                    Select select = new Select(dropdown);
                    select.selectByValue(String.valueOf(resultsPerPage));
                    selected = true;
                    System.out.println("[AdvancedSearch] ✓ Selected " + resultsPerPage + " results per page using Select.selectByValue");
                } catch (Exception e) {
                    System.out.println("[AdvancedSearch] Select.selectByValue failed: " + e.getMessage());
                }
            }
            
            // Strategy 3: JavaScript value change with change event
            if (!selected) {
                try {
                    ((JavascriptExecutor) driver).executeScript(
                        "arguments[0].value = arguments[1]; " +
                        "arguments[0].dispatchEvent(new Event('change', { bubbles: true })); " +
                        "arguments[0].dispatchEvent(new Event('input', { bubbles: true }));",
                        dropdown, String.valueOf(resultsPerPage));
                    selected = true;
                    System.out.println("[AdvancedSearch] ✓ Selected " + resultsPerPage + " results per page using JavaScript");
                } catch (Exception e) {
                    System.out.println("[AdvancedSearch] JavaScript selection failed: " + e.getMessage());
                }
            }
            
            // Strategy 4: Click and select option
            if (!selected) {
                try {
                    dropdown.click();
                    Thread.sleep(300);
                    WebElement option = dropdown.findElement(By.xpath(".//option[@value='" + resultsPerPage + "']"));
                    option.click();
                    selected = true;
                    System.out.println("[AdvancedSearch] ✓ Selected " + resultsPerPage + " results per page using click");
                } catch (Exception e) {
                    System.out.println("[AdvancedSearch] Click selection failed: " + e.getMessage());
                }
            }
            
            if (!selected) {
                System.out.println("[AdvancedSearch] All dropdown selection strategies failed, will try Next button approach");
                return;
            }
            
            // Wait for table to refresh after changing dropdown
            System.out.println("[AdvancedSearch] Waiting for table to refresh with " + resultsPerPage + " results...");
            Thread.sleep(2000);
            
        } catch (Exception e) {
            System.out.println("[AdvancedSearch] Error in changeResultsPerPage: " + e.getMessage());
            System.out.println("[AdvancedSearch] Will continue without changing dropdown - Next button fallback may still work");
            // Don't throw exception - let the caller handle it
        }
    }

    /**
     * Try to click Next button to go to next page of results
     */
    private boolean tryNextButton() {
        try {
            System.out.println("[AdvancedSearch] Looking for Next button...");
            
            // Scroll to ensure Next button is visible
            scrollAndWaitForFooter();
            
            // Extended selectors for Next button
            By[] nextButtonSelectors = new By[] {
                // DataTables standard selectors
                By.id("patientSearchTablesorter_next"),
                By.xpath("//a[@id='patientSearchTablesorter_next']"),
                By.xpath("//li[@id='patientSearchTablesorter_next']/a"),
                
                // Class-based selectors
                By.xpath("//a[contains(@class, 'paginate_button') and contains(@class, 'next')]"),
                By.xpath("//li[contains(@class, 'paginate_button') and contains(@class, 'next')]/a"),
                By.cssSelector("a.paginate_button.next"),
                By.cssSelector("li.paginate_button.next a"),
                
                // Text-based selectors
                By.xpath("//a[text()='Next']"),
                By.xpath("//a[normalize-space()='Next']"),
                By.xpath("//button[text()='Next']"),
                By.xpath("//li/a[text()='Next']"),
                
                // Pagination div selectors
                By.xpath("//div[@id='patientSearchTablesorter_paginate']//a[contains(@class, 'next')]"),
                By.xpath("//div[contains(@class, 'dataTables_paginate')]//a[contains(@class, 'next')]"),
                By.xpath("//div[contains(@class, 'pagination')]//a[text()='Next']"),
                
                // Wrapper-based selectors
                By.xpath("//div[@id='patientSearchTablesorter_wrapper']//a[contains(@class, 'next')]"),
                By.xpath("//div[contains(@class, 'dataTables_wrapper')]//a[text()='Next']"),
                
                // Generic pagination selectors
                By.xpath("//ul[contains(@class, 'pagination')]//a[text()='Next']"),
                By.xpath("//nav//a[text()='Next']"),
                By.xpath("//a[@rel='next']"),
                By.xpath("//button[@aria-label='Next']"),
                By.xpath("//a[@aria-label='Next page']")
            };
            
            WebElement nextButton = null;
            String foundSelector = "";
            
            for (By selector : nextButtonSelectors) {
                try {
                    WebDriverWait shortWait = new WebDriverWait(driver, Duration.ofSeconds(2));
                    nextButton = shortWait.until(ExpectedConditions.presenceOfElementLocated(selector));
                    if (nextButton != null && nextButton.isDisplayed()) {
                        // Check if button is not disabled
                        String classes = nextButton.getAttribute("class");
                        if (classes != null && (classes.contains("disabled") || classes.contains("inactive"))) {
                            System.out.println("[AdvancedSearch] Next button found but is disabled");
                            return false;
                        }
                        foundSelector = selector.toString();
                        System.out.println("[AdvancedSearch] Found Next button with: " + foundSelector);
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
            
            if (nextButton == null) {
                System.out.println("[AdvancedSearch] Next button not found with any selector");
                return false;
            }
            
            // Scroll button into view
            ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center', behavior: 'smooth'});", nextButton);
            Thread.sleep(500);
            
            // Highlight for debugging
            try {
                ((JavascriptExecutor) driver).executeScript(
                    "arguments[0].style.border='3px solid blue'; arguments[0].style.backgroundColor='lightblue';", nextButton);
                Thread.sleep(300);
            } catch (Exception ignored) {
            }
            
            // Click Next button
            try {
                nextButton.click();
                System.out.println("[AdvancedSearch] ✓ Clicked Next button");
            } catch (Exception e) {
                // Fallback: JavaScript click
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", nextButton);
                System.out.println("[AdvancedSearch] ✓ Clicked Next button using JavaScript");
            }
            
            Thread.sleep(1500); // Wait for page transition
            return true;
            
        } catch (Exception e) {
            System.out.println("[AdvancedSearch] Error clicking Next button: " + e.getMessage());
            return false;
        }
    }
    
    private boolean hasNoResultsMessage() {
        for (By candidate : NO_RESULTS_CANDIDATES) {
            try {
                List<WebElement> matches = driver.findElements(candidate);
                for (WebElement el : matches) {
                    if (el.isDisplayed()) {
                        return true;
                    }
                }
            } catch (NoSuchElementException ignore) {
            }
        }
        return false;
    }
}
