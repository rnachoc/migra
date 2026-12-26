"""Shared Java sources that do not depend on the planted traps, except the DAO base class (trap 7).

Author: Ignacio Rodriguez Caro
"""


def dates(pkg: str) -> str:
    """Conversion between dates and text."""
    return f"""package {pkg}.support;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

/**
 * yyyy-MM-dd conversion used by the API. Dates are calendar days, kept in UTC.
 */
public final class Dates {{

    private static final String PATTERN = "yyyy-MM-dd";

    private Dates() {{
    }}

    private static SimpleDateFormat format() {{
        SimpleDateFormat f = new SimpleDateFormat(PATTERN);
        f.setLenient(false);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f;
    }}

    public static String format(Date date) {{
        return date == null ? null : format().format(date);
    }}

    public static Date parse(String text) {{
        if (text == null || text.length() == 0) {{
            return null;
        }}
        try {{
            return format().parse(text);
        }} catch (ParseException e) {{
            throw new IllegalArgumentException("not a yyyy-MM-dd date: " + text, e);
        }}
    }}

    public static boolean isIsoDate(String text) {{
        if (text == null || text.length() != PATTERN.length()) {{
            return false;
        }}
        try {{
            format().parse(text);
            return true;
        }} catch (ParseException e) {{
            return false;
        }}
    }}
}}
"""


def generic_dao(pkg: str) -> str:
    """Interface that every DAO extends."""
    return f"""package {pkg}.persistence;

import java.util.List;

/**
 * Basic persistence operations shared by every DAO.
 */
public interface GenericDao<T> {{

    T findById(Long id);

    List<T> findAll();

    void save(T entity);

    void update(T entity);

    void delete(T entity);

    long count();
}}
"""


def abstract_dao(pkg: str, criteria: bool) -> str:
    """Base class of the DAOs. Trap 7 uses the old Criteria API of Hibernate, and the clean form HQL."""
    if criteria:
        imports = """import org.hibernate.Criteria;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Projections;
import org.hibernate.criterion.Restrictions;
"""
        body = """    @SuppressWarnings("unchecked")
    protected T findOneBy(String property, Object value) {
        return (T) criteria().add(Restrictions.eq(property, value)).uniqueResult();
    }

    @SuppressWarnings("unchecked")
    protected List<T> search(String property, String prefix, int first, int max) {
        return criteria().add(Restrictions.like(property, prefix + "%"))
                .addOrder(Order.asc("code"))
                .setFirstResult(first)
                .setMaxResults(max)
                .list();
    }

    protected long countLike(String property, String prefix) {
        Number n = (Number) criteria().add(Restrictions.like(property, prefix + "%"))
                .setProjection(Projections.rowCount())
                .uniqueResult();
        return n == null ? 0 : n.longValue();
    }

    @SuppressWarnings("deprecation")
    private Criteria criteria() {
        return session().createCriteria(type);
    }
"""
    else:
        imports = ""
        body = """    protected T findOneBy(String property, Object value) {
        List<T> found = session().createQuery("from " + type.getSimpleName() + " where " + property + " = :v", type)
                .setParameter("v", value)
                .setMaxResults(1)
                .list();
        return found.isEmpty() ? null : found.get(0);
    }

    protected List<T> search(String property, String prefix, int first, int max) {
        return session().createQuery("from " + type.getSimpleName() + " where " + property
                + " like :p order by code", type)
                .setParameter("p", prefix + "%")
                .setFirstResult(first)
                .setMaxResults(max)
                .list();
    }

    protected long countLike(String property, String prefix) {
        return session().createQuery("select count(e) from " + type.getSimpleName() + " e where e." + property
                + " like :p", Long.class)
                .setParameter("p", prefix + "%")
                .uniqueResult();
    }
"""
    return f"""package {pkg}.persistence.hibernate;

import java.util.List;
{imports}import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import {pkg}.persistence.GenericDao;

/**
 * Base class for Hibernate DAOs. Property names passed to the helpers are constants from subclasses,
 * never user input.
 */
public abstract class AbstractHibernateDao<T> implements GenericDao<T> {{

    protected final Class<T> type;

    @Autowired
    private SessionFactory sessionFactory;

    protected AbstractHibernateDao(Class<T> type) {{
        this.type = type;
    }}

    protected Session session() {{
        return sessionFactory.getCurrentSession();
    }}

    @Override
    public T findById(Long id) {{
        return id == null ? null : session().get(type, id);
    }}

    @Override
    public List<T> findAll() {{
        return session().createQuery("from " + type.getSimpleName() + " order by code", type).list();
    }}

    @Override
    public void save(T entity) {{
        session().persist(entity);
        session().flush();
    }}

    @Override
    public void update(T entity) {{
        session().update(entity);
    }}

    @Override
    public void delete(T entity) {{
        session().delete(entity);
    }}

    @Override
    public long count() {{
        return session().createQuery("select count(e) from " + type.getSimpleName() + " e", Long.class)
                .uniqueResult();
    }}

{body}}}
"""


def service_support(pkg: str) -> dict[str, str]:
    """Exceptions and the page object that the services share."""
    return {
        "service/NotFoundException.java": f"""package {pkg}.service;

/**
 * Thrown when a requested record does not exist. Mapped to HTTP 404.
 */
public class NotFoundException extends RuntimeException {{

    private static final long serialVersionUID = 1L;

    public NotFoundException(String what, String key) {{
        super(what + " not found: " + key);
    }}
}}
""",
        "service/validation/ValidationException.java": f"""package {pkg}.service.validation;

/**
 * Thrown when input breaks a business rule. Mapped to HTTP 400.
 */
public class ValidationException extends RuntimeException {{

    private static final long serialVersionUID = 1L;

    public ValidationException(String message) {{
        super(message);
    }}
}}
""",
        "service/dto/PageDto.java": f"""package {pkg}.service.dto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One page of search results.
 */
public class PageDto<T> {{

    private final List<T> items;
    private final int page;
    private final int size;
    private final long total;

    public PageDto(List<T> items, int page, int size, long total) {{
        this.items = Collections.unmodifiableList(new ArrayList<T>(items));
        this.page = page;
        this.size = size;
        this.total = total;
    }}

    public List<T> getItems() {{
        return items;
    }}

    public int getPage() {{
        return page;
    }}

    public int getSize() {{
        return size;
    }}

    public long getTotal() {{
        return total;
    }}
}}
""",
    }


def web_support(pkg: str) -> dict[str, str]:
    """Error handler, health endpoint and the class that starts Jetty."""
    return {
        "web/api/ApiExceptionHandler.java": f"""package {pkg}.web.api;

import java.util.Collections;
import java.util.Map;
import org.apache.log4j.Logger;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import {pkg}.service.NotFoundException;
import {pkg}.service.validation.ValidationException;

/**
 * Maps service exceptions to HTTP status codes. Internal errors return a generic message.
 */
@ControllerAdvice
public class ApiExceptionHandler {{

    private static final Logger LOG = Logger.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    @ResponseBody
    public Map<String, String> notFound(NotFoundException e) {{
        return Collections.singletonMap("error", e.getMessage());
    }}

    @ExceptionHandler({{ValidationException.class, IllegalArgumentException.class}})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ResponseBody
    public Map<String, String> badRequest(RuntimeException e) {{
        return Collections.singletonMap("error", e.getMessage());
    }}

    @ExceptionHandler({{ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class}})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ResponseBody
    public Map<String, String> malformed(Exception e) {{
        return Collections.singletonMap("error", "malformed request");
    }}

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    @ResponseBody
    public Map<String, String> methodNotAllowed(HttpRequestMethodNotSupportedException e) {{
        return Collections.singletonMap("error", e.getMessage());
    }}

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    @ResponseBody
    public Map<String, String> internal(Exception e) {{
        LOG.error("request failed", e);
        return Collections.singletonMap("error", "internal error");
    }}
}}
""",
        "web/api/HealthController.java": f"""package {pkg}.web.api;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Liveness and database check. Not authenticated.
 */
@RestController
public class HealthController {{

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @RequestMapping(value = "/health", method = RequestMethod.GET)
    public Map<String, Object> health() {{
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("status", "UP");
        out.put("database", jdbcTemplate.queryForObject("select 1", Integer.class));
        return out;
    }}
}}
""",
        "web/BrisaServer.java": f"""package {pkg}.web;

import java.util.EnumSet;
import javax.servlet.DispatcherType;
import org.apache.log4j.Logger;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.FilterHolder;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.springframework.web.context.ContextLoaderListener;
import org.springframework.web.filter.DelegatingFilterProxy;
import org.springframework.web.servlet.DispatcherServlet;

/**
 * Embedded Jetty server for Brisa Pedidos. Configuration comes from brisa.properties and system properties.
 */
public final class BrisaServer {{

    private static final Logger LOG = Logger.getLogger(BrisaServer.class);

    private final Server server;

    public BrisaServer(String host, int port) {{
        server = new Server();
        ServerConnector connector = new ServerConnector(server);
        connector.setHost(host);
        connector.setPort(port);
        server.addConnector(connector);

        ServletContextHandler context = new ServletContextHandler(ServletContextHandler.NO_SESSIONS);
        context.setContextPath("/");
        context.setInitParameter("contextConfigLocation", "classpath:spring/root-context.xml");
        context.addEventListener(new ContextLoaderListener());
        context.addFilter(new FilterHolder(new DelegatingFilterProxy("springSecurityFilterChain")), "/*",
                EnumSet.of(DispatcherType.REQUEST));
        ServletHolder dispatcher = new ServletHolder("dispatcher", new DispatcherServlet());
        dispatcher.setInitParameter("contextConfigLocation", "classpath:spring/web-context.xml");
        dispatcher.setInitOrder(1);
        context.addServlet(dispatcher, "/");
        server.setHandler(context);
    }}

    public void start() throws Exception {{
        server.start();
        LOG.info("Brisa Pedidos listening on port " + port());
    }}

    public void stop() throws Exception {{
        server.stop();
    }}

    public int port() {{
        return ((ServerConnector) server.getConnectors()[0]).getLocalPort();
    }}

    public static void main(String[] args) throws Exception {{
        BrisaServer app = new BrisaServer(System.getProperty("brisa.http.host", "127.0.0.1"),
                Integer.getInteger("brisa.http.port", 8080));
        app.start();
        app.server.join();
    }}
}}
""",
    }
