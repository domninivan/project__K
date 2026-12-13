import styles from "./Catalog.module.css";

export default function CatalogState({ loading, error, onRetry, loadingText, emptyText }) {
  return (
    <div className={`${styles.panel} ${styles.state}`} role={error && !loading ? "alert" : "status"}>
      <p>{loading ? loadingText : error || emptyText}</p>
      {!loading && error && onRetry && <button type="button" onClick={onRetry}>Повторить</button>}
    </div>
  );
}
