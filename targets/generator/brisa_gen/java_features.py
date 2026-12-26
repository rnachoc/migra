"""Feature classes that carry the traps. Each trap has a planted form and a clean, migration-safe form.

Paths are relative to the module source root, under the base package directory.

Author: Ignacio Rodriguez Caro
"""

from .domain import Entity


def services(pkg: str, traps: set[int], entities: list[Entity]) -> dict[str, str]:
    """Returns every feature class, by path. Each planted trap selects the form of its class."""
    out: dict[str, str] = {}
    out["service/integration/OrderXmlExporter.java"] = _xml_exporter(pkg, 1 in traps)
    out.update(_stock_client(pkg, 2 in traps))
    out["service/admin/AuditRegistry.java"] = _audit_registry(pkg, 3 in traps, entities)
    out["service/imports/CsvImportService.java"] = _csv_import(pkg, 9 in traps)
    out["service/reports/MonthlyReportService.java"] = _monthly_report(pkg, 10 in traps)
    out["service/integration/OrderSignatureService.java"] = _signature(pkg, 11 in traps)
    out["service/admin/DiagnosticsService.java"] = _diagnostics(pkg, 12 in traps)
    out["service/pricing/DiscountEngine.java"] = _discount(pkg, 13 in traps)
    out["service/jobs/JobGuard.java"] = _job_guard(pkg, 14 in traps)
    out["service/jobs/StockSyncJob.java"] = _stock_job(pkg)
    out["service/jobs/JobRunner.java"] = _job_runner(pkg, 14 in traps)
    out["service/validation/FamilyCodeValidator.java"] = _family_code(pkg, 17 in traps)
    out["service/reports/CarrierWeekService.java"] = _carrier_week(pkg, 18 in traps)
    return out


def _xml_exporter(pkg: str, jaxb: bool) -> str:
    """Order as XML: with the JAXB of the JDK (trap 1) or written by hand."""
    if jaxb:
        return f"""package {pkg}.service.integration;

import java.io.StringWriter;
import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Marshaller;
import javax.xml.bind.annotation.XmlRootElement;
import org.springframework.stereotype.Service;
import {pkg}.service.dto.SalesOrderDto;

/**
 * Exports an order as XML for the accounting system, with JAXB.
 */
@Service
public class OrderXmlExporter {{

    private final JAXBContext context;

    public OrderXmlExporter() throws JAXBException {{
        context = JAXBContext.newInstance(OrderXml.class);
    }}

    public String export(SalesOrderDto order) {{
        OrderXml xml = new OrderXml();
        xml.code = order.getCode();
        xml.customerId = order.getCustomerId();
        xml.total = order.getTotal() == null ? null : order.getTotal().toPlainString();
        xml.status = order.getStatus();
        try {{
            Marshaller marshaller = context.createMarshaller();
            StringWriter out = new StringWriter();
            marshaller.marshal(xml, out);
            return out.toString();
        }} catch (JAXBException e) {{
            throw new IllegalStateException("cannot export order " + order.getCode(), e);
        }}
    }}

    /** XML shape agreed with accounting. */
    @XmlRootElement(name = "order")
    public static class OrderXml {{
        public String code;
        public Integer customerId;
        public String total;
        public String status;
    }}
}}
"""
    return f"""package {pkg}.service.integration;

import org.springframework.stereotype.Service;
import {pkg}.service.dto.SalesOrderDto;

/**
 * Exports an order as XML for the accounting system. Values are escaped by hand.
 */
@Service
public class OrderXmlExporter {{

    public String export(SalesOrderDto order) {{
        StringBuilder sb = new StringBuilder("<?xml version=\\"1.0\\" encoding=\\"UTF-8\\"?><order>");
        element(sb, "code", order.getCode());
        element(sb, "customerId", order.getCustomerId() == null ? null : order.getCustomerId().toString());
        element(sb, "total", order.getTotal() == null ? null : order.getTotal().toPlainString());
        element(sb, "status", order.getStatus());
        return sb.append("</order>").toString();
    }}

    private static void element(StringBuilder sb, String name, String value) {{
        if (value == null) {{
            return;
        }}
        sb.append('<').append(name).append('>');
        for (char c : value.toCharArray()) {{
            switch (c) {{
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '&':
                    sb.append("&amp;");
                    break;
                default:
                    sb.append(c);
            }}
        }}
        sb.append("</").append(name).append('>');
    }}
}}
"""


def _stock_client(pkg: str, jaxws: bool) -> dict[str, str]:
    """Client of the stock service: JAX-WS of the JDK (trap 2) or plain HTTP."""
    if jaxws:
        return {
            "service/integration/StockPort.java": f"""package {pkg}.service.integration;

import javax.jws.WebService;

/**
 * SOAP interface of the warehouse stock service.
 */
@WebService(targetNamespace = "urn:brisa:stock")
public interface StockPort {{
    int stock(String sku);
}}
""",
            "service/integration/StockClient.java": f"""package {pkg}.service.integration;

import java.net.MalformedURLException;
import java.net.URL;
import javax.xml.namespace.QName;
import javax.xml.ws.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * JAX-WS client of the warehouse stock service.
 */
@Component
public class StockClient {{

    private static final String NS = "urn:brisa:stock";

    @Value("${{brisa.stock.url}}")
    private String endpoint;

    public int unitsInStock(String sku) {{
        try {{
            Service service = Service.create(new URL(endpoint + "?wsdl"), new QName(NS, "StockService"));
            return service.getPort(new QName(NS, "StockPort"), StockPort.class).stock(sku);
        }} catch (MalformedURLException e) {{
            throw new IllegalStateException("bad brisa.stock.url", e);
        }}
    }}
}}
""",
        }
    return {
        "service/integration/StockClient.java": f"""package {pkg}.service.integration;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Plain HTTP client of the warehouse stock service.
 */
@Component
public class StockClient {{

    private static final int TIMEOUT_MS = 5000;

    @Value("${{brisa.stock.plain-url}}")
    private String endpoint;

    public int unitsInStock(String sku) {{
        try {{
            HttpURLConnection c = (HttpURLConnection) new URL(endpoint + "?sku=" + URLEncoder.encode(sku, "UTF-8"))
                    .openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            try {{
                return Integer.parseInt(in.readLine().trim());
            }} finally {{
                in.close();
            }}
        }} catch (IOException e) {{
            throw new IllegalStateException("stock service unavailable", e);
        }}
    }}
}}
""",
    }


def _audit_registry(pkg: str, by_name: bool, entities: list[Entity]) -> str:
    """List of audited classes. Trap 3 reads the javax annotation by name from a file."""
    classes = ", ".join(f"{e.name}.class" for e in entities)
    imports = "\n".join(f"import {pkg}.domain.{e.name};" for e in entities)
    if by_name:
        resolve = """    @SuppressWarnings("unchecked")
    private static Class<? extends Annotation> auditAnnotation() {
        try {
            Properties config = PropertiesLoaderUtils.loadAllProperties("brisa-audit.properties");
            return (Class<? extends Annotation>) Class.forName(config.getProperty("audit.annotation"));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read brisa-audit.properties", e);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("audit annotation not found", e);
        }
    }
"""
        extra = "import java.io.IOException;\n"
        extra2 = "import java.util.Properties;\n"
        extra3 = "import org.springframework.core.io.support.PropertiesLoaderUtils;\n"
    else:
        resolve = """    private static Class<? extends Annotation> auditAnnotation() {
        return javax.persistence.Entity.class;
    }
"""
        extra = extra2 = extra3 = ""
    return f"""package {pkg}.service.admin;

{extra}import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
{extra2}{extra3}import org.springframework.stereotype.Service;
{imports}

/**
 * Lists the classes whose changes are audited: those carrying the audit annotation.
 */
@Service
public class AuditRegistry {{

    private static final List<Class<?>> CANDIDATES = Arrays.<Class<?>>asList({classes});

    public List<String> auditedClasses() {{
        Class<? extends Annotation> annotation = auditAnnotation();
        List<String> out = new ArrayList<String>();
        for (Class<?> c : CANDIDATES) {{
            if (c.isAnnotationPresent(annotation)) {{
                out.add(c.getSimpleName());
            }}
        }}
        return out;
    }}

{resolve}}}
"""


def _csv_import(pkg: str, platform_charset: bool) -> str:
    """Import of customers. Trap 9 reads the file with the default charset of the platform."""
    reader = (
        "new InputStreamReader(in)"
        if platform_charset
        else 'new InputStreamReader(in, Charset.forName("windows-1252"))'
    )
    charset_import = "" if platform_charset else "import java.nio.charset.Charset;\n"
    return f"""package {pkg}.service.imports;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
{charset_import}import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import {pkg}.service.CustomerService;
import {pkg}.service.dto.CustomerDto;
import {pkg}.service.validation.ValidationException;

/**
 * Imports customers from the CSV files exported by the old sales terminals: code;name;email per line.
 * The terminals write Windows-1252.
 */
@Service
public class CsvImportService {{

    private static final int MAX_LINES = 1000;

    @Autowired
    private CustomerService customerService;

    public List<String> importCustomers(InputStream in) throws IOException {{
        BufferedReader reader = new BufferedReader({reader});
        List<String> imported = new ArrayList<String>();
        try {{
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null) {{
                if (line.trim().length() == 0) {{
                    continue;
                }}
                if (++count > MAX_LINES) {{
                    throw new ValidationException("too many lines, the limit is " + MAX_LINES);
                }}
                String[] cols = line.split(";", -1);
                if (cols.length != 3) {{
                    throw new ValidationException("line " + count + " must have 3 columns");
                }}
                CustomerDto dto = new CustomerDto();
                dto.setCode(cols[0].trim());
                dto.setName(cols[1].trim());
                dto.setEmail(cols[2].trim());
                dto.setActive(true);
                dto.setCreditLimit(BigDecimal.ZERO);
                imported.add(customerService.create(dto).getName());
            }}
        }} finally {{
            reader.close();
        }}
        return imported;
    }}
}}
"""


def _monthly_report(pkg: str, jre_locale: bool) -> str:
    """Line of the monthly report. Trap 10 formats it with the Spanish locale data of the JRE."""
    if jre_locale:
        body = """        SimpleDateFormat format = new SimpleDateFormat("EEE dd MMM yyyy", SPANISH);
        format.setTimeZone(UTC);
        return format.format(day) + " | " + NumberFormat.getCurrencyInstance(SPANISH).format(amount);"""
        top = "import java.text.NumberFormat;\nimport java.text.SimpleDateFormat;\n"
        mid = "import java.util.Locale;\nimport java.util.TimeZone;\n"
        consts = (
            '    private static final Locale SPANISH = new Locale("es", "ES");\n\n'
            '    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");\n\n'
        )
    else:
        body = """        return Dates.format(day) + " | " + amount.setScale(2, RoundingMode.HALF_UP).toPlainString() + " EUR";"""
        top = "import java.math.RoundingMode;\n"
        mid = ""
        consts = ""
    return f"""package {pkg}.service.reports;

import java.math.BigDecimal;
{top}import java.util.Date;
{mid}import org.springframework.stereotype.Service;
import {pkg}.support.Dates;

/**
 * One line of the monthly sales report printed for the branch managers.
 */
@Service
public class MonthlyReportService {{

{consts}    public String line(String isoDate, BigDecimal amount) {{
        Date day = Dates.parse(isoDate);
        if (day == null || amount == null) {{
            throw new IllegalArgumentException("date and amount are required");
        }}
{body}
    }}
}}
"""


def _signature(pkg: str, sun_misc: bool) -> str:
    """Signature of an order. Trap 11 encodes it with sun.misc.BASE64Encoder."""
    encode = "new sun.misc.BASE64Encoder().encode(digest)" if sun_misc else "Base64.getEncoder().encodeToString(digest)"
    imp = "" if sun_misc else "import java.util.Base64;\n"
    return f"""package {pkg}.service.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
{imp}import org.springframework.stereotype.Service;

/**
 * Signature printed on delivery notes: SHA-512 of the order code, in Base64.
 */
@Service
public class OrderSignatureService {{

    public String sign(String orderCode) {{
        try {{
            byte[] digest = MessageDigest.getInstance("SHA-512").digest(orderCode.getBytes(StandardCharsets.UTF_8));
            return {encode};
        }} catch (NoSuchAlgorithmException e) {{
            throw new IllegalStateException("SHA-512 not available", e);
        }}
    }}
}}
"""


def _diagnostics(pkg: str, reflection: bool) -> str:
    """Diagnostics of the admin page. Trap 12 reads a private field of ArrayList."""
    if reflection:
        capacity = """    private int bufferCapacity() {
        try {
            Field field = ArrayList.class.getDeclaredField("elementData");
            field.setAccessible(true);
            return ((Object[]) field.get(recentEvents)).length;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
"""
        imp = "import java.lang.reflect.Field;\n"
    else:
        capacity = """    private int bufferCapacity() {
        return BUFFER_SIZE;
    }
"""
        imp = ""
    return f"""package {pkg}.service.admin;

{imp}import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Runtime diagnostics shown on the admin page.
 */
@Service
public class DiagnosticsService {{

    private static final int BUFFER_SIZE = 25;

    private final ArrayList<String> recentEvents = new ArrayList<String>(BUFFER_SIZE);

    public synchronized void record(String event) {{
        if (recentEvents.size() == BUFFER_SIZE) {{
            recentEvents.remove(0);
        }}
        recentEvents.add(event);
    }}

    public synchronized Map<String, Object> snapshot() {{
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("eventBufferCapacity", bufferCapacity());
        out.put("eventsBuffered", recentEvents.size());
        return out;
    }}

{capacity}}}
"""


def _discount(pkg: str, nashorn: bool) -> str:
    """Volume discounts: JavaScript on Nashorn (trap 13) or plain Java."""
    if nashorn:
        return f"""package {pkg}.service.pricing;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import javax.script.Invocable;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import javax.script.ScriptException;
import org.springframework.stereotype.Service;

/**
 * Volume discounts. The rules are JavaScript (discount-rules.js) so sales can change them without a release.
 */
@Service
public class DiscountEngine {{

    public synchronized BigDecimal quote(int quantity, BigDecimal unitPrice) {{
        ScriptEngine engine = new ScriptEngineManager().getEngineByName("nashorn");
        Reader rules = new InputStreamReader(getClass().getResourceAsStream("/discount-rules.js"),
                StandardCharsets.UTF_8);
        try {{
            engine.eval(rules);
            Object amount = ((Invocable) engine).invokeFunction("discount", quantity, unitPrice.doubleValue());
            return BigDecimal.valueOf(((Number) amount).doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }} catch (ScriptException e) {{
            throw new IllegalStateException("discount rules failed", e);
        }} catch (NoSuchMethodException e) {{
            throw new IllegalStateException("discount rules have no discount function", e);
        }} finally {{
            try {{
                rules.close();
            }} catch (IOException e) {{
                throw new IllegalStateException(e);
            }}
        }}
    }}
}}
"""
    return f"""package {pkg}.service.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;

/**
 * Volume discounts: 10 percent from 10 units, 15 percent from 50 units.
 */
@Service
public class DiscountEngine {{

    public BigDecimal quote(int quantity, BigDecimal unitPrice) {{
        BigDecimal gross = unitPrice.multiply(BigDecimal.valueOf(quantity));
        BigDecimal factor = quantity >= 50 ? new BigDecimal("0.85") : quantity >= 10 ? new BigDecimal("0.90")
                : BigDecimal.ONE;
        return gross.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    }}
}}
"""


def _job_guard(pkg: str, security_manager: bool) -> str:
    """Stops jobs from ending the JVM. Trap 14 does it with a Security Manager."""
    if security_manager:
        return f"""package {pkg}.service.jobs;

import java.security.Permission;
import javax.annotation.PostConstruct;
import org.springframework.stereotype.Component;

/**
 * Batch jobs must never stop the JVM. A Security Manager turns System.exit from job threads into an exception.
 */
@Component
public class JobGuard {{

    @PostConstruct
    public void install() {{
        if (!(System.getSecurityManager() instanceof NoExitSecurityManager)) {{
            System.setSecurityManager(new NoExitSecurityManager());
        }}
    }}

    static final class NoExitSecurityManager extends SecurityManager {{
        @Override
        public void checkPermission(Permission perm) {{
            boolean exit = perm instanceof RuntimePermission && perm.getName().startsWith("exitVM");
            if (exit && Thread.currentThread().getName().startsWith(JobRunner.THREAD_PREFIX)) {{
                throw new SecurityException("jobs may not stop the JVM");
            }}
        }}

        @Override
        public void checkPermission(Permission perm, Object context) {{
            checkPermission(perm);
        }}
    }}
}}
"""
    return f"""package {pkg}.service.jobs;

import org.springframework.stereotype.Component;

/**
 * Batch jobs must never stop the JVM. The job runner reports failures instead of exiting.
 */
@Component
public class JobGuard {{

    public boolean exitAllowed() {{
        return false;
    }}
}}
"""


def _stock_job(pkg: str) -> str:
    """Quartz job that syncs the stock. It is the same in every variant."""
    return f"""package {pkg}.service.jobs;

import org.apache.log4j.Logger;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.SchedulerException;
import org.springframework.context.ApplicationContext;

/**
 * Nightly stock synchronisation, scheduled by Quartz (see root-context.xml).
 */
public class StockSyncJob implements Job {{

    private static final Logger LOG = Logger.getLogger(StockSyncJob.class);

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {{
        try {{
            ApplicationContext spring = (ApplicationContext) context.getScheduler().getContext()
                    .get("applicationContext");
            String status = spring.getBean(JobRunner.class).runStockSync(false);
            LOG.info("nightly stock sync: " + status);
        }} catch (SchedulerException e) {{
            throw new JobExecutionException(e);
        }}
    }}
}}
"""


def _job_runner(pkg: str, legacy_exit: bool) -> str:
    """Runs jobs on their own threads. With trap 14 the job calls System.exit."""
    if legacy_exit:
        on_fatal = """                    // Kept from the first version of the job: stop the process on corrupt data.
                    System.exit(2);
                    status.set("EXITED");
                } catch (SecurityException e) {
                    status.set("EXIT_BLOCKED");"""
        guard = ""
    else:
        on_fatal = """                    status.set(guard.exitAllowed() ? "EXITED" : "FAILED");"""
        guard = "\n    @Autowired\n    private JobGuard guard;\n"
    return f"""package {pkg}.service.jobs;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import {pkg}.service.admin.DiagnosticsService;

/**
 * Runs batch jobs on their own threads, named with THREAD_PREFIX.
 */
@Service
public class JobRunner {{

    public static final String THREAD_PREFIX = "brisa-job-";

    private static final long TIMEOUT_MS = 30000;

    private final AtomicInteger sequence = new AtomicInteger();

    @Autowired
    private DiagnosticsService diagnostics;
{guard}
    /** Runs the stock sync and waits. corruptData simulates the fatal case the job cannot recover from. */
    public String runStockSync(final boolean corruptData) {{
        final AtomicReference<String> status = new AtomicReference<String>("RUNNING");
        Thread job = new Thread(new Runnable() {{
            @Override
            public void run() {{
                try {{
                    if (!corruptData) {{
                        status.set("OK");
                        return;
                    }}
{on_fatal}
                }} catch (RuntimeException e) {{
                    status.set("FAILED");
                }}
            }}
        }}, THREAD_PREFIX + sequence.incrementAndGet());
        job.start();
        try {{
            job.join(TIMEOUT_MS);
        }} catch (InterruptedException e) {{
            Thread.currentThread().interrupt();
            return "INTERRUPTED";
        }}
        diagnostics.record("stock-sync " + status.get());
        return status.get();
    }}
}}
"""


def _family_code(pkg: str, commons_lang: bool) -> str:
    """Check of a family code. Trap 17 uses isAlpha of commons-lang 2, which accepts empty text."""
    check = (
        "code == null || StringUtils.isAlpha(code)"
        if commons_lang
        else 'code == null || code.length() == 0 || code.matches("\\\\p{L}+")'
    )
    imp = "import org.apache.commons.lang.StringUtils;\n" if commons_lang else ""
    return f"""package {pkg}.service.validation;

{imp}import org.springframework.stereotype.Component;

/**
 * A product family code is optional. When present it contains letters only.
 */
@Component
public class FamilyCodeValidator {{

    public boolean isValid(String code) {{
        return {check};
    }}
}}
"""


def _carrier_week(pkg: str, joda_pattern: bool) -> str:
    """Week label for the carrier. Trap 18 writes it with a pattern of Joda-Time."""
    if joda_pattern:
        top = "import java.util.Locale;\nimport org.joda.time.LocalDate;\nimport org.joda.time.format.DateTimeFormat;\n"
        bottom = ""
        fmt = """DateTimeFormat.forPattern("xxxx-'W'ww").withLocale(Locale.US)"""
    else:
        top = "import org.joda.time.LocalDate;\n"
        bottom = "import org.joda.time.format.ISODateTimeFormat;\n"
        fmt = "ISODateTimeFormat.weekyearWeek()"
    return f"""package {pkg}.service.reports;

{top}import org.joda.time.format.DateTimeFormatter;
{bottom}import org.springframework.stereotype.Service;

/**
 * Week label for the carrier feed (the carrier's system is configured in en-US).
 */
@Service
public class CarrierWeekService {{

    private static final DateTimeFormatter WEEK = {fmt};

    public String weekLabel(String isoDate) {{
        return WEEK.print(LocalDate.parse(isoDate));
    }}
}}
"""
