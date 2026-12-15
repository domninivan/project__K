export default function ActionError({ title, message, children }) {
  return (
    <div className="action-error" role="alert">
      <span className="action-error__icon" aria-hidden="true">!</span>
      <div className="action-error__content">
        <h3>{title}</h3>
        <p>{message}</p>
        {children}
      </div>
    </div>
  );
}
