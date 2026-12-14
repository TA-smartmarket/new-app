document.getElementById("admin-login-form").onsubmit = async event => {
 event.preventDefault();
 const form = event.currentTarget;
 const button = form.querySelector("button");
 const error = document.getElementById("login-error");
 button.disabled = true;
 error.hidden = true;
 try {
  const response = await fetch("/api/login", {method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({username:form.elements.username.value,password:form.elements.password.value})});
  const result = await response.json();
  if (!response.ok) throw Error(result.error || "Login gagal.");
  if (!["admin", "super_admin"].includes(result.role)) throw Error("Halaman ini hanya untuk admin dan superadmin.");
  sessionStorage.setItem("sc_admin_token", result.token);
  sessionStorage.setItem("sc_admin_name", result.name);
  sessionStorage.setItem("sc_admin_role", result.role);
  sessionStorage.setItem("sc_admin_requires_change", String(result.must_change_password));
  location.replace(result.must_change_password ? "/admin/change-password" : "/admin/dashboard");
 } catch (failure) {
  error.textContent = failure.message;
  error.hidden = false;
  button.disabled = false;
 }
};
