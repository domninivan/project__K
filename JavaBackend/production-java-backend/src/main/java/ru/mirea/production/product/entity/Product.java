package ru.mirea.production.product.entity;

import jakarta.persistence.*;

@Entity
@Table(name="product")
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Integer id;

    @Column(name = "title", nullable = false, length = 100, unique = true)
    private String title;

    @Column(name = "description", length = 4000)
    private String description;

    @Column(name = "article", nullable = false, length = 64, unique = true)
    private String article;

    @Column(name = "unit", nullable = false, length = 10)
    private String unit = "PCS";

    @Column(name = "material", length = 200)
    private String material;

    @Column(name = "length_mm", precision = 12, scale = 3)
    private java.math.BigDecimal lengthMm;

    @Column(name = "width_mm", precision = 12, scale = 3)
    private java.math.BigDecimal widthMm;

    @Column(name = "height_mm", precision = 12, scale = 3)
    private java.math.BigDecimal heightMm;

    @Column(name = "diameter_mm", precision = 12, scale = 3)
    private java.math.BigDecimal diameterMm;

    @Column(name = "image_url", length = 1000)
    private String imageUrl;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "version", nullable = false)
    private long version;

    public String getArticle() { return article; }
    public void setArticle(String value) { this.article = value; }

    public String getUnit() { return unit; }
    public void setUnit(String value) { this.unit = value; }

    public String getMaterial() { return material; }
    public void setMaterial(String value) { this.material = value; }

    public java.math.BigDecimal getLengthMm() { return lengthMm; }
    public void setLengthMm(java.math.BigDecimal value) { this.lengthMm = value; }

    public java.math.BigDecimal getWidthMm() { return widthMm; }
    public void setWidthMm(java.math.BigDecimal value) { this.widthMm = value; }

    public java.math.BigDecimal getHeightMm() { return heightMm; }
    public void setHeightMm(java.math.BigDecimal value) { this.heightMm = value; }

    public java.math.BigDecimal getDiameterMm() { return diameterMm; }
    public void setDiameterMm(java.math.BigDecimal value) { this.diameterMm = value; }

    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String value) { this.imageUrl = value; }

    public boolean isActive() { return active; }
    public void setActive(boolean value) { this.active = value; }

    public long getVersion() { return version; }
    public void setVersion(long value) { this.version = value; }

    public Product(){}

    public Product(String title, String description) {
        this.title = title;
        this.description = description;
    }

    public Integer getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    @Override
    public String toString() {
        return "Product{" +
                "id=" + id +
                ", title='" + title + '\'' +
                ", description='" + description + '\'' +
                '}';
    }
}
