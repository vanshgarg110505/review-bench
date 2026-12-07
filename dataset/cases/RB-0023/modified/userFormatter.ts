export interface Address {
  street: string;
  city: string;
  postalCode?: string;
}

export interface User {
  name: string;
  address?: Address;
}

export function formatCity(user: User): string {
  return user.address!.city.toUpperCase();
}
