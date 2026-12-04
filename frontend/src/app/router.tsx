import { createBrowserRouter, Navigate } from 'react-router-dom'
import { AdminLayout } from './layouts/AdminLayout'
import { StoreLayout } from './layouts/StoreLayout'
import { LoginPage } from '../features/auth/LoginPage'
import { RegisterPage } from '../features/auth/RegisterPage'
import { ShopHomePage } from '../features/catalog/ShopHomePage'
import { ProductDetailPage } from '../features/catalog/ProductDetailPage'
import { CartPage } from '../features/cart/CartPage'
import { AddressBookPage } from '../features/address/AddressBookPage'
import { CheckoutPage } from '../features/checkout/CheckoutPage'
import { DemoCashierPage } from '../features/payment/DemoCashierPage'
import { MyOrdersPage } from '../features/order/MyOrdersPage'
import { OrderDetailPage } from '../features/order/OrderDetailPage'
import { CouponsPage } from '../features/coupon/CouponsPage'
import { AftersalesPage } from '../features/aftersale/AftersalesPage'
import { PointsPage } from '../features/points/PointsPage'
import { AdminDashboardPage } from '../features/admin/AdminDashboardPage'
import { AdminProductsPage } from '../features/admin/AdminProductsPage'
import { AdminCouponsPage } from '../features/admin/AdminCouponsPage'
import { AdminOrdersPage } from '../features/admin/AdminOrdersPage'
import { AdminAftersalesPage } from '../features/admin/AdminAftersalesPage'
import { AdminReconciliationPage } from '../features/admin/AdminReconciliationPage'
import { AdminOpsPage } from '../features/admin/AdminOpsPage'

export const router = createBrowserRouter([
  {
    path: '/',
    element: <Navigate to="/shop" replace />,
  },
  {
    path: '/login',
    element: <LoginPage />,
  },
  {
    path: '/register',
    element: <RegisterPage />,
  },
  {
    path: '/shop',
    element: <StoreLayout />,
    children: [
      { index: true, element: <ShopHomePage /> },
      { path: 'products/:productId', element: <ProductDetailPage /> },
      { path: 'cart', element: <CartPage /> },
      { path: 'checkout', element: <CheckoutPage /> },
      { path: 'pay/:orderNo', element: <DemoCashierPage /> },
      { path: 'orders', element: <MyOrdersPage /> },
      { path: 'orders/:orderNo', element: <OrderDetailPage /> },
      { path: 'addresses', element: <AddressBookPage /> },
      { path: 'coupons', element: <CouponsPage /> },
      { path: 'aftersales', element: <AftersalesPage /> },
      { path: 'points', element: <PointsPage /> },
    ],
  },
  {
    path: '/admin',
    element: <AdminLayout />,
    children: [
      { index: true, element: <AdminDashboardPage /> },
      { path: 'products', element: <AdminProductsPage /> },
      { path: 'coupons', element: <AdminCouponsPage /> },
      { path: 'orders', element: <AdminOrdersPage /> },
      { path: 'aftersales', element: <AdminAftersalesPage /> },
      { path: 'reconciliation', element: <AdminReconciliationPage /> },
      { path: 'ops', element: <AdminOpsPage /> },
    ],
  },
])
