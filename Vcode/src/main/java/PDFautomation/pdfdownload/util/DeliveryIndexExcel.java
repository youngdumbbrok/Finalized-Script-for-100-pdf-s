package PDFautomation.pdfdownload.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// ...existing code...
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

public class DeliveryIndexExcel {
    private final Workbook workbook;
    private final Map<String, Sheet> siteSheets;
    private final Map<String, Integer> siteRowCounts;
    private final File file;

    public DeliveryIndexExcel(Path filePath, List<String> siteNames) throws IOException {
        this.file = filePath.toFile();
        if (file.exists()) {
            try (FileInputStream fis = new FileInputStream(file)) {
                this.workbook = new XSSFWorkbook(fis);
            }
        } else {
            this.workbook = new XSSFWorkbook();
        }
        this.siteSheets = new HashMap<>();
        this.siteRowCounts = new HashMap<>();
        for (String site : siteNames) {
            Sheet sheet = workbook.getSheet(site);
            if (sheet == null) {
                sheet = workbook.createSheet(site);
                Row header = sheet.createRow(0);
                header.createCell(0).setCellValue("AccountNumber");
                header.createCell(1).setCellValue("LastName");
                header.createCell(2).setCellValue("FirstName");
                header.createCell(3).setCellValue("PDFPath");
                siteRowCounts.put(site, 1);
            } else {
                siteRowCounts.put(site, sheet.getLastRowNum() + 1);
            }
            siteSheets.put(site, sheet);
        }
    }

    public synchronized void addEntry(String site, String accountNumber, String firstName, String lastName, String pdfPath) {
        Sheet sheet = siteSheets.get(site);
        int rowNum = siteRowCounts.get(site);
        Row row = sheet.createRow(rowNum);
        row.createCell(0).setCellValue(accountNumber);
        row.createCell(1).setCellValue(lastName);
        row.createCell(2).setCellValue(firstName);
        row.createCell(3).setCellValue(pdfPath);
        siteRowCounts.put(site, rowNum + 1);
    }

    public synchronized void save() throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file)) {
            workbook.write(fos);
        }
    }

    public void close() throws IOException {
        workbook.close();
    }
}
