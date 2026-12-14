package ru.mirea.production.product;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.mirea.production.product.dao.ProductDAO;
import ru.mirea.production.product.dto.*;
import ru.mirea.production.product.service.ProductService;
import ru.mirea.production.planning.service.OrderRouteService;
import ru.mirea.production.security.*;
import ru.mirea.production.user.entity.Role;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class ProductCatalogPostgresTest {
    @Autowired ProductService products;
    @Autowired OrderRouteService routes;
    @Autowired DataSource dataSource;
    @Autowired ProductDAO productDAO;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TokenService tokens;
    JdbcTemplate jdbc;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("db.url", () -> System.getenv("JAVA_MIGRATION_TEST_URL"));
        r.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        r.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        r.add("JWT_SECRET_BASE64", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }
    @BeforeEach void setup() { jdbc = new JdbcTemplate(dataSource); actor(Role.ADMIN); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void fieldsVersionUniquenessAndValidation() {
        int id = create();
        var p = products.getProduct(id);
        assertEquals("PCS", p.getUnit()); assertEquals(0, p.getVersion());
        assertEquals(0, new BigDecimal("120.500").compareTo(p.getLengthMm()));
        var request = write(p.getArticle(), p.getTitle(), 0L);
        assertEquals(1, products.updateProduct(id, request).product().getVersion());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> products.updateProduct(id, request)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> products.updateProduct(id, write(p.getArticle(), p.getTitle(), null))).getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> products.createProduct(write(p.getArticle(), "Other " + UUID.randomUUID(), null))).getStatusCode().value());
        int before = jdbc.queryForObject("SELECT count(*) FROM product", Integer.class);
        assertThrows(ResponseStatusException.class, () -> products.createProduct(new ProductWriteRequest(
                "BAD", "Bad", "KG", null, null, BigDecimal.ZERO, null, null, null, "javascript:alert(1)", null)));
        assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM product", Integer.class));
        actor(Role.MANAGER);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> products.updateProduct(id, write("X", "X", 1L)));
    }

    @Test void routeReplacementPreservesIdsReordersAndRollsBackInvalidBatches() {
        int id = create();
        var first = products.replaceOperations(id, route(0, op(null, 1, "CUTTING", 45), op(null, 2, "TURNING", 120)));
        int a = first.operations().get(0).getId(), b = first.operations().get(1).getId();
        var swapped = products.replaceOperations(id, route(1, op(b, 1, "TURNING", 140), op(a, 2, "CUTTING", 55)));
        assertEquals(List.of(b, a), swapped.operations().stream().map(o -> o.getId()).toList());
        int foreign = products.replaceOperations(create(), route(0, op(null, 1, "DRILLING", 80))).operations().get(0).getId();
        for (var invalid : List.of(
                route(2, op(a, 1, "CUTTING", 1), op(foreign, 2, "TURNING", 2)),
                route(2, op(a, 1, "CUTTING", 1), op(a, 2, "TURNING", 2)),
                route(2, op(a, 1, "CUTTING", 1), op(b, 1, "TURNING", 2)),
                route(2), route(2, op(a, 2, "CUTTING", 1)),
                route(2, op(a, 1, "UNKNOWN", 1)), route(2, op(a, 1, "CUTTING", 0)))) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> products.replaceOperations(id, invalid)).getStatusCode().value());
        }
        assertEquals(2, products.getProduct(id).getVersion());
        assertEquals(140, products.getProductDetails(id).operations().get(0).getTimePerUnitSeconds());
        var replaced = products.replaceOperations(id, route(2, op(a, 1, "CUTTING", 60), op(null, 2, "INSPECTION", 30)));
        assertEquals(a, replaced.operations().get(0).getId());
        assertNotEquals(b, replaced.operations().get(1).getId());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM product_operation WHERE id=?", Integer.class, b));
    }

    @Test void snapshotsStayImmutableAndArchiveBlocksOnlyNewOrders() throws Exception {
        int id = create();
        var first = products.replaceOperations(id, route(0, op(null, 1, "TURNING", 45)));
        int oldOp = first.operations().get(0).getId();
        int oldOrder = order(id);
        actor(Role.PLANNER);
        var frozen = routes.preparePlan(oldOrder).items();
        actor(Role.ADMIN);
        products.replaceOperations(id, route(1, op(null, 1, "MILLING", 105)));
        int newOrder = order(id);
        actor(Role.PLANNER);
        assertEquals(frozen, routes.preparePlan(oldOrder).items());
        assertEquals(105, routes.preparePlan(newOrder).items().get(0).operations().get(0).timePerUnitSeconds());
        assertEquals(oldOp, frozen.get(0).operations().get(0).operationId());
        actor(Role.ADMIN);
        products.archiveProduct(id, new ProductVersionRequest(2L));
        assertFalse(products.getProductDetails(id).product().isActive());
        assertTrue(products.getAllProducts().stream().noneMatch(p -> p.getId() == id));
        assertTrue(products.getAdminProducts(true).stream().anyMatch(p -> p.product().getId() == id));
        assertTrue(products.getAdminProducts(false).stream().noneMatch(p -> p.product().getId() == id));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> products.getOrderableProduct(id)).getStatusCode().value());
        actor(Role.PLANNER); assertEquals(frozen, routes.preparePlan(oldOrder).items());
        String manager = token(Role.MANAGER);
        mvc.perform(post("/api/orders").header("Authorization", manager).contentType("application/json")
                .content("{\"dueDate\":\"2099-01-01\",\"customer\":{\"customerName\":\"Factory\",\"email\":\"a@b.org\"},\"items\":[{\"productId\":"+id+",\"quantity\":1}]}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/products/" + id).header("Authorization", manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    }

    @Test void apiSecurityExpandedDtosAndRequestValidation() throws Exception {
        String admin = token(Role.ADMIN);
        var request = write("TEST-" + UUID.randomUUID(), "Test " + UUID.randomUUID(), null);
        String body = json.writeValueAsString(request);
        mvc.perform(post("/api/admin/products").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for (Role role : List.of(Role.MANAGER, Role.PLANNER)) {
            String token = token(role);
            mvc.perform(post("/api/admin/products").header("Authorization", token).contentType("application/json").content(body))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/products").header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/products/1/operations").header("Authorization", token).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
        var result = mvc.perform(post("/api/admin/products").header("Authorization", admin).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.article").value(request.article()))
                .andExpect(jsonPath("$.lengthMm").value(120.5)).andExpect(jsonPath("$.unit").value("PCS"))
                .andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.operations").isArray()).andReturn();
        int id = json.readTree(result.getResponse().getContentAsString()).get("id").asInt();
        mvc.perform(put("/api/admin/products/"+id).header("Authorization",admin).contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/products/"+id+"/operations").header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(route(0,op(null,1,"CUTTING",20)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/admin/products/"+id).header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(write(request.article(),request.title(),0L))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(post("/api/admin/products/"+id+"/archive").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(post("/api/admin/products").header("Authorization",admin).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/products?includeInactive=true").header("Authorization",admin)).andExpect(status().isOk());
        actor(Role.ADMIN);
        for (String url : List.of("http://example.org/a.png", "//example.org/a.png", "/../secret.png", "images/%2e%2e/a.png")) {
            var bad = new ProductWriteRequest(request.article(), request.title(), "PCS", null,null,null,null,null,null,url,null);
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> products.createProduct(bad)).getStatusCode().value());
        }
    }

    @Test void concurrentUpdatesRejectOneStaleWriter() throws Exception {
        int id = create(); var p = products.getProduct(id);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Integer> update = () -> {
                actor(Role.ADMIN); start.await();
                try { products.updateProduct(id, write(p.getArticle(),p.getTitle(),0L)); return 200; }
                catch (ResponseStatusException ex) { return ex.getStatusCode().value(); }
                finally { SecurityContextHolder.clearContext(); }
            };
            var a=executor.submit(update); var b=executor.submit(update); start.countDown();
            assertEquals(Set.of(200,409),Set.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));
            assertEquals(1, products.getProduct(id).getVersion());
        }
    }

    @Test void firstSnapshotWaitsForWholeRouteEdit() throws Exception {
        int id=create(); products.replaceOperations(id,route(0,op(null,1,"CUTTING",45)));
        int order=order(id);
        var changed=new CountDownLatch(1); var release=new CountDownLatch(1); var started=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var writer=executor.submit(() -> {
                actor(Role.ADMIN);
                try { return new TransactionTemplate(transactions).execute(tx -> {
                    productDAO.lockProduct(id);
                    products.replaceOperations(id,route(1,op(null,1,"TURNING",105),op(null,2,"INSPECTION",30)));
                    changed.countDown();
                    try { if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); }
                    catch(InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                    return true;
                }); } finally { SecurityContextHolder.clearContext(); }
            });
            try {
                assertTrue(changed.await(10,TimeUnit.SECONDS));
                var reader=executor.submit(() -> {
                    actor(Role.PLANNER);started.countDown();
                    try { return routes.preparePlan(order); } finally { SecurityContextHolder.clearContext(); }
                });
                assertTrue(started.await(5,TimeUnit.SECONDS));
                assertThrows(TimeoutException.class,()->reader.get(300,TimeUnit.MILLISECONDS));
                release.countDown();assertTrue(writer.get(10,TimeUnit.SECONDS));
                var ops=reader.get(10,TimeUnit.SECONDS).items().get(0).operations();
                assertEquals(2,ops.size());assertEquals(105,ops.get(0).timePerUnitSeconds());
                assertEquals(30,ops.get(1).timePerUnitSeconds());
            } finally { release.countDown(); }
        }
    }

    private ProductWriteRequest write(String article,String title,Long version) {
        return new ProductWriteRequest(article,title,"PCS","Detailed description "+"x".repeat(350),"Steel 45",
                new BigDecimal("120.500"),null,null,new BigDecimal("25"),"/images/shaft.png",version);
    }
    private int create() { return products.createProduct(write("TEST-"+UUID.randomUUID(),"Test "+UUID.randomUUID(),null)).product().getId(); }
    private ProductOperationsRequest route(long version,ProductOperationsRequest.Operation... ops) { return new ProductOperationsRequest(version,List.of(ops)); }
    private ProductOperationsRequest.Operation op(Integer id,int seq,String type,int seconds) { return new ProductOperationsRequest.Operation(id,seq,type,seconds); }
    private int order(int product) {
        int id=jdbc.queryForObject("INSERT INTO production_order(due_date) VALUES ('2099-01-01') RETURNING id",Integer.class);
        jdbc.update("INSERT INTO production_order_item(order_id,product_id,quantity) VALUES (?,?,10)",id,product);return id;
    }
    private void actor(Role role) {
        var p=new AppPrincipal(1L,"Test","test","unused",role,true);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,p.getAuthorities()));
    }
    private String token(Role role) {
        String username="catalog-"+UUID.randomUUID();
        long id=jdbc.queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Test',?,'unused',?) RETURNING id",Long.class,username,role.name());
        return "Bearer "+tokens.issue(new AppPrincipal(id,"Test",username,"unused",role,true)).accessToken();
    }
}
