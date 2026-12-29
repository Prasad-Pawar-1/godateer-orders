import { Routes } from '@angular/router';
import { accountGuard } from './auth/account.guard';
import { customerCartGuard } from './cart/customer-cart.guard';
import { adminGuard } from './admin/admin.guard';
import { Home } from './home';

export const routes: Routes = [
  { path: '', pathMatch: 'full', title: 'Home | Godateer Orders', component: Home },
  { path: 'cart', title: 'Cart | Godateer Orders', canActivate: [customerCartGuard],
    loadComponent: () => import('./cart/cart-page').then(module => module.CartPage) },
  { path: 'checkout', title: 'Checkout | Godateer Orders', canActivate: [customerCartGuard],
    data: { checkout: true }, loadComponent: () => import('./cart/cart-page').then(module => module.CartPage) },
  { path: 'orders', title: 'My Orders | Godateer Orders', canActivate: [customerCartGuard],
    loadComponent: () => import('./orders/order-page').then(module => module.OrderPage) },
  { path: 'orders/:id', title: 'Order Details | Godateer Orders', canActivate: [customerCartGuard],
    loadComponent: () => import('./orders/order-page').then(module => module.OrderPage) },
  { path: 'admin/orders', title: 'Manage Orders | Godateer Orders', canActivate: [adminGuard],
    data: { staff: true }, loadComponent: () => import('./orders/order-page').then(module => module.OrderPage) },
  { path: 'admin/orders/:id', title: 'Staff Order Details | Godateer Orders', canActivate: [adminGuard],
    data: { staff: true }, loadComponent: () => import('./orders/order-page').then(module => module.OrderPage) },
  { path: 'admin/serviceable-pins', title: 'Serviceable PIN Codes | Godateer Orders', canActivate: [adminGuard],
    loadComponent: () => import('./admin/serviceable-pins').then(module => module.ServiceablePins) },
  {
    path: 'admin-access',
    title: 'Administrator Access | Godateer Orders',
    loadComponent: () => import('./admin/admin-access').then(module => module.AdminAccess),
  },
  {
    path: 'admin/customers',
    title: 'Customers | Godateer Orders',
    canActivate: [adminGuard],
    loadComponent: () => import('./admin/admin-customers').then(module => module.AdminCustomers),
  },
  {
    path: 'admin/products',
    title: 'Manage Products | Godateer Orders',
    canActivate: [adminGuard],
    loadComponent: () => import('./admin/admin-products').then(module => module.AdminProducts),
  },
  {
    path: 'admin/accounts',
    title: 'Administrators | Godateer Orders',
    canActivate: [adminGuard],
    data: { ownerOnly: true },
    loadComponent: () => import('./admin/admin-accounts').then(module => module.AdminAccounts),
  },
  {
    path: 'admin',
    title: 'Admin Dashboard | Godateer Orders',
    canActivate: [adminGuard],
    loadComponent: () => import('./admin/admin-dashboard').then(module => module.AdminDashboard),
  },
  {
    path: 'accept-invitation',
    title: 'Accept Invitation | Godateer Orders',
    loadComponent: () => import('./admin/accept-invitation').then(module => module.AcceptInvitation),
  },
  {
    path: 'forgot-password',
    title: 'Forgot Password | Godateer Orders',
    loadComponent: () => import('./auth/password-recovery').then(module => module.PasswordRecovery),
  },
  {
    path: 'reset-password',
    title: 'Reset Password | Godateer Orders',
    data: { resetPassword: true },
    loadComponent: () => import('./auth/password-recovery').then(module => module.PasswordRecovery),
  },
  {
    path: 'login',
    title: 'Sign In | Godateer Orders',
    loadComponent: () => import('./auth/login').then((module) => module.Login),
  },
  {
    path: 'account',
    title: 'My Account | Godateer Orders',
    canActivate: [accountGuard],
    loadComponent: () => import('./auth/account').then((module) => module.Account),
  },
  {
    path: 'resend-verification',
    title: 'Resend Verification Email | Godateer Orders',
    loadComponent: () => import('./auth/resend-verification').then((module) => module.ResendVerification),
  },
  {
    path: 'register',
    title: 'Create Account | Godateer Orders',
    loadComponent: () => import('./register/register').then((module) => module.Register),
  },
];
