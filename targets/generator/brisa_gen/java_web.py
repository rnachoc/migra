"""Web module sources that are not per-entity: the operations controller and the Java security config.

Author: Ignacio Rodriguez Caro
"""


def operations_controller(pkg: str) -> str:
    """REST controller of the features, where the oracles can see most traps."""
    return f"""package {pkg}.web.api;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import {pkg}.service.ProductService;
import {pkg}.service.SalesOrderService;
import {pkg}.service.admin.AuditRegistry;
import {pkg}.service.admin.DiagnosticsService;
import {pkg}.service.dto.ProductDto;
import {pkg}.service.imports.CsvImportService;
import {pkg}.service.integration.OrderSignatureService;
import {pkg}.service.integration.OrderXmlExporter;
import {pkg}.service.integration.StockClient;
import {pkg}.service.jobs.JobRunner;
import {pkg}.service.pricing.DiscountEngine;
import {pkg}.service.reports.CarrierWeekService;
import {pkg}.service.reports.MonthlyReportService;
import {pkg}.service.validation.ValidationException;

/**
 * Operations that are not plain CRUD: documents, reports, pricing, imports, stock and admin.
 */
@RestController
public class OperationsController {{

    private static final int MAX_QUANTITY = 100000;

    @Autowired
    private SalesOrderService salesOrderService;

    @Autowired
    private ProductService productService;

    @Autowired
    private OrderXmlExporter xmlExporter;

    @Autowired
    private OrderSignatureService signatureService;

    @Autowired
    private StockClient stockClient;

    @Autowired
    private MonthlyReportService monthlyReport;

    @Autowired
    private CarrierWeekService carrierWeek;

    @Autowired
    private DiscountEngine discountEngine;

    @Autowired
    private CsvImportService csvImport;

    @Autowired
    private AuditRegistry auditRegistry;

    @Autowired
    private DiagnosticsService diagnostics;

    @Autowired
    private JobRunner jobRunner;

    @RequestMapping(value = "/api/sales-orders/{{id}}/export.xml", method = RequestMethod.GET,
            produces = "application/xml")
    public String exportOrder(@PathVariable("id") Long id) {{
        return xmlExporter.export(salesOrderService.get(id));
    }}

    @RequestMapping(value = "/api/sales-orders/{{id}}/signature", method = RequestMethod.GET)
    public Map<String, String> signature(@PathVariable("id") Long id) {{
        Map<String, String> out = new LinkedHashMap<String, String>();
        String code = salesOrderService.get(id).getCode();
        out.put("code", code);
        out.put("signature", signatureService.sign(code));
        return out;
    }}

    @RequestMapping(value = "/api/stock/{{sku}}", method = RequestMethod.GET)
    public Map<String, Object> stock(@PathVariable("sku") String sku) {{
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("sku", sku);
        out.put("units", stockClient.unitsInStock(sku));
        return out;
    }}

    @RequestMapping(value = "/api/reports/monthly-line", method = RequestMethod.GET,
            produces = "text/plain;charset=UTF-8")
    public String monthlyLine(@RequestParam("date") String date, @RequestParam("amount") BigDecimal amount) {{
        return monthlyReport.line(date, amount);
    }}

    @RequestMapping(value = "/api/reports/carrier-week", method = RequestMethod.GET,
            produces = "text/plain;charset=UTF-8")
    public String carrierWeek(@RequestParam("date") String date) {{
        return carrierWeek.weekLabel(date);
    }}

    @RequestMapping(value = "/api/pricing/quote", method = RequestMethod.GET)
    public Map<String, Object> quote(@RequestParam("sku") String sku, @RequestParam("qty") int quantity) {{
        if (quantity < 1 || quantity > MAX_QUANTITY) {{
            throw new ValidationException("qty must be between 1 and " + MAX_QUANTITY);
        }}
        ProductDto product = productService.getByCode(sku);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("sku", sku);
        out.put("qty", quantity);
        out.put("amount", discountEngine.quote(quantity, product.getPrice()));
        return out;
    }}

    @RequestMapping(value = "/api/imports/customers", method = RequestMethod.POST, consumes = "text/csv")
    public List<String> importCustomers(HttpServletRequest request) throws IOException {{
        return csvImport.importCustomers(request.getInputStream());
    }}

    @RequestMapping(value = "/api/admin/audited-classes", method = RequestMethod.GET)
    public List<String> auditedClasses() {{
        return auditRegistry.auditedClasses();
    }}

    @RequestMapping(value = "/api/admin/diagnostics", method = RequestMethod.GET)
    public Map<String, Object> diagnostics() {{
        return diagnostics.snapshot();
    }}

    @RequestMapping(value = "/api/admin/jobs/stock-sync", method = RequestMethod.POST)
    public Map<String, String> runStockSync(
            @RequestParam(value = "corruptData", defaultValue = "false") boolean corruptData) {{
        Map<String, String> out = new LinkedHashMap<String, String>();
        out.put("status", jobRunner.runStockSync(corruptData));
        return out;
    }}
}}
"""


def security_java(pkg: str) -> str:
    """Security settings in Java that extend WebSecurityConfigurerAdapter (trap 16)."""
    return f"""package {pkg}.web.security;

import java.io.IOException;
import java.util.Properties;
import java.util.TreeSet;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.authentication.configurers.provisioning.InMemoryUserDetailsManagerConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.builders.WebSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
import org.springframework.security.config.http.SessionCreationPolicy;

/**
 * HTTP Basic for the API. Users come from users.properties: name=password,AUTHORITY.
 */
@Configuration
@EnableWebSecurity
public class WebSecurityConfig extends WebSecurityConfigurerAdapter {{

    @Override
    protected void configure(AuthenticationManagerBuilder auth) throws Exception {{
        Properties users = loadUsers();
        InMemoryUserDetailsManagerConfigurer<AuthenticationManagerBuilder> store = auth.inMemoryAuthentication();
        for (String name : new TreeSet<String>(users.stringPropertyNames())) {{
            String[] parts = users.getProperty(name).split(",");
            store.withUser(name).password(parts[0]).authorities(parts[1]);
        }}
    }}

    @Override
    public void configure(WebSecurity web) {{
        web.ignoring().antMatchers("/health");
    }}

    @Override
    protected void configure(HttpSecurity http) throws Exception {{
        http.csrf().disable()
                .sessionManagement().sessionCreationPolicy(SessionCreationPolicy.STATELESS).and()
                .authorizeRequests()
                .antMatchers("/api/admin/**").hasRole("ADMIN")
                .antMatchers("/api/**").authenticated()
                .anyRequest().denyAll()
                .and().httpBasic();
    }}

    private static Properties loadUsers() {{
        try {{
            return PropertiesLoaderUtils.loadAllProperties("users.properties");
        }} catch (IOException e) {{
            throw new IllegalStateException("cannot read users.properties", e);
        }}
    }}
}}
"""


def server_start_test(pkg: str) -> str:
    """JUnit 4 test that starts the server on H2 and calls it over HTTP."""
    return f"""package {pkg}.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Properties;
import java.util.Base64;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/**
 * Starts the embedded server on a free port against an in-memory H2 database and calls a few endpoints.
 */
public class BrisaServerStartTest {{

    private static BrisaServer server;

    @BeforeClass
    public static void start() throws Exception {{
        System.setProperty("brisa.jdbc.url", "jdbc:h2:mem:brisa;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        System.setProperty("brisa.jdbc.driver", "org.h2.Driver");
        System.setProperty("brisa.jdbc.user", "sa");
        System.setProperty("brisa.jdbc.password", "");
        System.setProperty("brisa.hibernate.dialect", "org.hibernate.dialect.H2Dialect");
        System.setProperty("brisa.db.init", "true");
        System.setProperty("brisa.scheduler.autostart", "false");
        server = new BrisaServer("127.0.0.1", 0);
        server.start();
    }}

    @AfterClass
    public static void stop() throws Exception {{
        if (server != null) {{
            server.stop();
        }}
    }}

    private static String basicAuth() throws IOException {{
        Properties users = PropertiesLoaderUtils.loadAllProperties("users.properties");
        String password = users.getProperty("ventas").split(",")[0];
        return "Basic " + Base64.getEncoder().encodeToString(("ventas:" + password).getBytes("UTF-8"));
    }}

    private static HttpURLConnection get(String path, boolean authenticated) throws IOException {{
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + server.port() + path).openConnection();
        if (authenticated) {{
            c.setRequestProperty("Authorization", basicAuth());
        }}
        return c;
    }}

    private static String body(HttpURLConnection c) throws IOException {{
        InputStream in = c.getInputStream();
        try {{
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {{
                out.write(buffer, 0, n);
            }}
            return new String(out.toByteArray(), "UTF-8");
        }} finally {{
            in.close();
        }}
    }}

    @Test
    public void healthIsUpWithoutCredentials() throws Exception {{
        HttpURLConnection c = get("/health", false);
        assertEquals(200, c.getResponseCode());
        assertTrue(body(c).contains("UP"));
    }}

    @Test
    public void apiNeedsCredentials() throws Exception {{
        assertEquals(401, get("/api/customers", false).getResponseCode());
    }}

    @Test
    public void listsTheSeededCustomers() throws Exception {{
        HttpURLConnection c = get("/api/customers", true);
        assertEquals(200, c.getResponseCode());
        assertTrue(body(c).contains("CLI-000001"));
    }}
}}
"""
