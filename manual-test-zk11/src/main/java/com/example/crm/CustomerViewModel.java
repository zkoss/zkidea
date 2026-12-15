package com.example.crm;

import java.util.List;

import org.zkoss.bind.annotation.Command;

/** ViewModel behind the Marketplace screenshot of the ViewModel hint comment (#57). */
public class CustomerViewModel {
	private String name = "Acme Corp.";
	private String email = "orders@acme.example";

	public String getName() { return name; }
	public void setName(String name) { this.name = name; }
	public String getEmail() { return email; }
	public void setEmail(String email) { this.email = email; }
	public List<String> getOrders() { return List.of("SO-10231", "SO-10232"); }

	@Command
	public void save() { }
}
