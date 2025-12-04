package PDFautomation.pdfdownload.pages;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;

import PDFautomation.pdfdownload.util.WebDriverUtils;

public class CarePlanPage {

    private final WebDriver driver;
    private final WebDriverWait wait;

    private static final By CAREPLAN_TOOL = By.xpath("//span[@class='quick-tool-desc' and normalize-space()='CarePlan']");
    private static final By DIALOG = By.cssSelector("div.ui-dialog[role='dialog'], div.ui-dialog.ui-widget");
    private static final By PDF_LINK = By.xpath("//a[span[text()='PDF']]");
    
    // Extended selectors for Print tab (from screenshot analysis)
    private static final By[] PRINT_TAB_SELECTORS = new By[] {
        By.id("printTabs_2_center"),
        By.xpath("//li[@id='printTabs_2_center']"),
        By.xpath("//li[@id='printTabs_2_center']/a"),
        By.xpath("//a[@href='#printTabs_2']"),
        By.xpath("//li//a[contains(text(), 'Print')]"),
        By.xpath("//ul[@id='printTabs']//li[3]"),  // Usually 3rd tab
        By.xpath("//div[@id='printTabs']//li[contains(@class, 'ui-tabs-tab')][3]"),
        By.cssSelector("#printTabs_2_center"),
        By.cssSelector("li#printTabs_2_center a")
    };
    
    private static final By SUBSET_SELECT = By.id("subsetIdSelect");
    private static final By FINISH_BTN = By.xpath("//div[@id='printTabs_2']//button[.//span[normalize-space(.)='Finish & PDF']]");
    private static final By PDF_BUTTON = By.xpath("//button[contains(@class,'standard_button') and @id='PDFButton']");
    private static final By DIALOG_CLOSE_BUTTON = By.xpath(
            "//div[contains(@class,'ui-dialog') and @role='dialog' and not(contains(@style,'display: none'))]" +
            "//button[.//span[normalize-space()='Close'] or normalize-space()='Close']");

    private static final By[] IDT_CANDIDATES = new By[] {
        By.id("lp_quickview_3_center"),
        By.xpath("//li[contains(@id,'lp_quickview') and .//text()[contains(translate(., 'idt','IDT'),'IDT')]]"),
        By.xpath("//li[.//span and contains(translate(normalize-space(.//span/text()), 'idt','IDT'),'IDT')]")
    };

    public CarePlanPage(WebDriver driver, WebDriverWait wait) {
        this.driver = driver;
        this.wait = wait;
    }

    public Path generateIdtPdfAndDownload(Path downloadsDir) throws InterruptedException, IOException {
        // open care plan with robust JS click and retry
        WebElement carePlanEl = wait.until(ExpectedConditions.presenceOfElementLocated(CAREPLAN_TOOL));
        int attempts = 0;
        while (true) {
            try {
                wait.until(ExpectedConditions.elementToBeClickable(carePlanEl));
                ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", carePlanEl);
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", carePlanEl);
                break;
            } catch (Exception e) {
                if (++attempts > 3) throw e;
                // refetch element and retry
                carePlanEl = wait.until(ExpectedConditions.presenceOfElementLocated(CAREPLAN_TOOL));
            }
        }
        WebDriverUtils.switchToNewWindow(driver);

        // wait dialog, switch to its iframe
        wait.until(ExpectedConditions.visibilityOfElementLocated(DIALOG));
        boolean switched = WebDriverUtils.switchToFirstFrameInDialog(driver, wait);
        if (!switched) throw new RuntimeException("CarePlan dialog iframe missing");

        // find and click IDT
        WebElement idt = null;
        for (By b : IDT_CANDIDATES) {
            try {
                idt = new WebDriverWait(driver, Duration.ofSeconds(6)).until(ExpectedConditions.presenceOfElementLocated(b));
                if (idt != null) break;
            } catch (Exception ignored) {}
        }
        if (idt == null) throw new RuntimeException("IDT element not found in CarePlan frame");
        try {
            ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", idt);
            new WebDriverWait(driver, Duration.ofSeconds(6)).until(ExpectedConditions.elementToBeClickable(idt));
            idt.click();
        } catch (Exception e) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", idt);
        }

        // IMPORTANT: PDF button is in the SAME modal iframe as IDT.
        // Capture current window to detect the newly opened one after clicking PDF.
        String parentWindow = driver.getWindowHandle();
        // While still inside this iframe, locate and click the PDF link.
        WebElement pdfLink = wait.until(ExpectedConditions.presenceOfElementLocated(PDF_LINK));
        try {
            wait.until(ExpectedConditions.visibilityOf(pdfLink));
            wait.until(ExpectedConditions.elementToBeClickable(pdfLink));
            ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", pdfLink);
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", pdfLink);
        } catch (Exception e) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", pdfLink);
        }

        // Wait for the new window to open and then switch to it
        new WebDriverWait(driver, Duration.ofSeconds(10))
            .until(d -> d.getWindowHandles().size() > 1);
        String pdfWindow = null;
        for (String win : driver.getWindowHandles()) {
            if (!win.equals(parentWindow)) {
                driver.switchTo().window(win);
                pdfWindow = win;
                break;
            }
        }

        // Try multiple selectors for Print tab with increased timeout
        WebElement printTab = null;
        WebDriverWait longWait = new WebDriverWait(driver, Duration.ofSeconds(45));
        for (By selector : PRINT_TAB_SELECTORS) {
            try {
                printTab = longWait.until(ExpectedConditions.elementToBeClickable(selector));
                if (printTab != null && printTab.isDisplayed()) {
                    System.out.println("[CarePlan] Found Print tab with selector: " + selector);
                    break;
                }
            } catch (Exception e) {
                // Try next selector
            }
        }
        
        if (printTab == null) {
            throw new RuntimeException("Print tab not found with any selector after 45 seconds");
        }
        
        // Scroll into view and click
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center', behavior: 'smooth'});", printTab);
        Thread.sleep(300);
        try {
            printTab.click();
        } catch (Exception e) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", printTab);
        }
        
        wait.until(ExpectedConditions.visibilityOfElementLocated(SUBSET_SELECT));
        new Select(driver.findElement(SUBSET_SELECT)).selectByVisibleText("IDT");
        // Verify that 'IDT' is actually selected before proceeding
        try {
            new WebDriverWait(driver, Duration.ofSeconds(5)).until(d -> {
                try {
                    Select s = new Select(d.findElement(SUBSET_SELECT));
                    String txt = s.getFirstSelectedOption().getText();
                    return txt != null && txt.trim().equalsIgnoreCase("IDT");
                } catch (Exception e) {
                    return false;
                }
            });
        } catch (Exception e) {
            throw new RuntimeException("LifePlan View did not confirm 'IDT' selection before proceeding.");
        }
        WebElement button = driver.findElement(FINISH_BTN);
        ((JavascriptExecutor) driver).executeScript("arguments[0].click();", button);

        Thread.sleep(1500); // brief pause before final PDF trigger
        wait.until(ExpectedConditions.elementToBeClickable(PDF_BUTTON)).click();

        long startTime = System.currentTimeMillis();
        Path pdf = WebDriverUtils.waitForLatestPdf(downloadsDir, startTime, 60);

        // Close the PDF window and return to the parent window so we can continue using the same session
        if (pdfWindow != null) {
            try {
                driver.close();
            } catch (Exception ignore) {
            }
        }
        driver.switchTo().window(parentWindow);
        WebDriverUtils.resetToDefault(driver);
        
        return pdf;
    }

    public void closeCarePlanDialog() {
        try {
            WebElement closeBtn = driver.findElement(DIALOG_CLOSE_BUTTON);
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", closeBtn);
        } catch (Exception e) {
            WebDriverUtils.closeAnyOpenDialog(driver);
        } finally {
            WebDriverUtils.resetToDefault(driver);
        }
    }
}
