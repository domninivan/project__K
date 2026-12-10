package ru.mirea.production.product.dao;

import ru.mirea.production.product.entity.Product;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public class ProductDAOImpl implements ProductDAO{

    @Autowired
    private SessionFactory sessionFactory;

    @Override
    public List<Product> getAllProducts() {
        Session session = sessionFactory.getCurrentSession();
        List<Product> products = session
                .createQuery("from Product where active = true order by id", Product.class)
                .getResultList();
        return products;
    }


    @Override
    public Product getProduct(int id) {
        Session session = sessionFactory.getCurrentSession();
        return session.find(Product.class, id);
    }

    @Override public Product lockProduct(int id) {
        var session = sessionFactory.getCurrentSession();
        Product product = session.find(Product.class, id, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        // Refresh even if an order already loaded this product into the session.
        if (product != null) session.refresh(product, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return product;
    }
    @Override public List<Product> getProducts(boolean includeInactive) {
        return sessionFactory.getCurrentSession().createQuery(
                "from Product where :all = true or active = true order by id", Product.class)
                .setParameter("all", includeInactive).getResultList();
    }
    @Override public void save(Product product) { sessionFactory.getCurrentSession().persist(product); }
    @Override public void flush() { sessionFactory.getCurrentSession().flush(); }
    @Override public void checkUnique(Product product) {
        var count = sessionFactory.getCurrentSession().createQuery(
                "select count(p) from Product p where (p.article = :article or p.title = :title) "
                        + "and (:id is null or p.id <> :id)", Long.class)
                .setParameter("article", product.getArticle()).setParameter("title", product.getTitle())
                .setParameter("id", product.getId()).setHibernateFlushMode(org.hibernate.FlushMode.MANUAL).uniqueResult();
        if (count != 0) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "Артикул или название детали уже существует");
    }
}
