package com.mialmacen.app

import android.app.Activity
import android.os.Bundle
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Db(ctx: Activity) : SQLiteOpenHelper(ctx, "mialmacen.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE articles(id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT UNIQUE, name TEXT NOT NULL, stock INTEGER NOT NULL DEFAULT 0, minimum INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE movements(id INTEGER PRIMARY KEY AUTOINCREMENT, article_id INTEGER NOT NULL, type TEXT NOT NULL, qty INTEGER NOT NULL, service TEXT, note TEXT, date TEXT NOT NULL, FOREIGN KEY(article_id) REFERENCES articles(id))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("DELETE FROM movements WHERE substr(date,1,10) < date('now','-5 years')")
    }
}
class MainActivity : Activity() {
    private lateinit var db: Db
    private lateinit var root: LinearLayout
    private val green = 0xff18794e.toInt()
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); db=Db(this); showHome() }
    private fun base(title: String) {
        root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,24,24,24); setBackgroundColor(0xfff5f8f6.toInt()) }
        val sc=ScrollView(this); sc.addView(root); setContentView(sc)
        root.addView(TextView(this).apply { text=title; textSize=26f; setTextColor(green); typeface=Typeface.DEFAULT_BOLD; setPadding(0,0,0,18) })
    }
    private fun button(label:String, action:()->Unit) { root.addView(Button(this).apply { text=label; setOnClickListener{action()} }) }
    private fun field(hint:String): EditText { val e=EditText(this); e.hint=hint; e.textSize=16f; root.addView(e); return e }
    private fun msg(s:String) { root.addView(TextView(this).apply { text=s; textSize=16f; setPadding(0,10,0,10); setTextColor(0xff26332c.toInt()) }) }
    private fun showHome() {
        base("Mi Almacén")
        msg("Gestión local · Sin conexión · Datos guardados en este teléfono")
        val c=db.readableDatabase.rawQuery("SELECT COUNT(*), COALESCE(SUM(stock),0) FROM articles",null)
        c.moveToFirst(); msg("Artículos: ${c.getInt(0)}     Existencias totales: ${c.getInt(1)} unidades"); c.close()
        button("Artículos"){showArticles()}
        button("Registrar entrada"){movement("ENTRADA")}
        button("Registrar salida"){movement("SALIDA")}
        button("Consumo por servicio"){movement("CONSUMO")}
        button("Historial de movimientos"){history()}
        button("Avisos de stock mínimo"){lowStock()}
        button("Exportar copia de seguridad (CSV)"){exportBackup()}
    }
    private fun showArticles() {
        base("Artículos")
        val code=field("Código"); val name=field("Nombre del artículo"); val stock=field("Existencias iniciales"); val min=field("Stock mínimo")
        var editingId: Int? = null
        button("Guardar artículo") {
            val n=name.text.toString().trim(); val q=stock.text.toString().toIntOrNull()?:0; val m=min.text.toString().toIntOrNull()?:0
            if(n.isBlank()||q<0||m<0){Toast.makeText(this,"Revisa nombre y cantidades",Toast.LENGTH_LONG).show();return@button}
            val v=ContentValues().apply{put("code",code.text.toString().trim().ifBlank{null});put("name",n);put("minimum",m)}
            val id = if(editingId==null) { v.put("stock",q); db.writableDatabase.insert("articles",null,v) }
                     else { db.writableDatabase.update("articles",v,"id=?",arrayOf(editingId.toString())).toLong() }
            Toast.makeText(this,if(id==-1L)"No se guardó: comprueba que el código no esté repetido" else "Artículo guardado",Toast.LENGTH_LONG).show()
            showArticles()
        }
        val search=field("Buscar artículo por nombre o código")
        val list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}; root.addView(list)
        fun fillList(filter:String="") {
            list.removeAllViews()
            val cur=db.readableDatabase.rawQuery("SELECT id,code,name,stock,minimum FROM articles WHERE name LIKE ? OR COALESCE(code,'') LIKE ? ORDER BY name",arrayOf("%$filter%","%$filter%"))
            while(cur.moveToNext()) {
                val id=cur.getInt(0); val c=cur.getString(1)?: "—"; val n=cur.getString(2); val st=cur.getInt(3); val mn=cur.getInt(4)
                val row=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,12,0,12)}
                row.addView(TextView(this).apply{text="$n · Código: $c · $st uds. · Mínimo $mn";textSize=16f})
                row.addView(Button(this).apply{text="Editar";setOnClickListener{
                    editingId=id;code.setText(c.takeUnless{it=="—"}?: "");name.setText(n);stock.setText(st.toString());min.setText(mn.toString())
                    Toast.makeText(this@MainActivity,"Modifica los datos y pulsa Guardar artículo",Toast.LENGTH_LONG).show()
                }})
                row.addView(Button(this).apply{text="Eliminar";setOnClickListener{
                    val has=db.readableDatabase.rawQuery("SELECT COUNT(*) FROM movements WHERE article_id=?",arrayOf(id.toString()));has.moveToFirst();val used=has.getInt(0)>0;has.close()
                    if(used) Toast.makeText(this@MainActivity,"No se puede eliminar: tiene movimientos en el historial",Toast.LENGTH_LONG).show()
                    else {db.writableDatabase.delete("articles","id=?",arrayOf(id.toString()));fillList(search.text.toString())}
                }})
                list.addView(row)
            }
            cur.close()
        }
        search.addTextChangedListener(object: android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){fillList(s?.toString()?: "")}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        fillList()
        button("Volver"){showHome()}
    }
    private fun movement(type:String) {
        base(if(type=="CONSUMO")"Consumo por servicio" else "Registrar $type")
        val names=mutableListOf<String>(); val ids=mutableListOf<Int>()
        val cur=db.readableDatabase.rawQuery("SELECT id,name FROM articles ORDER BY name",null)
        while(cur.moveToNext()){ids.add(cur.getInt(0));names.add(cur.getString(1))};cur.close()
        if(ids.isEmpty()){msg("Primero registra algún artículo.");button("Volver"){showHome()};return}
        val sp=Spinner(this);sp.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,names);root.addView(sp)
        val qty=field("Cantidad en unidades"); val service=field("Servicio / departamento (si procede)"); val note=field("Observaciones (opcional)")
        button("Guardar movimiento") {
            val q=qty.text.toString().toIntOrNull()?:0
            if(q<=0){Toast.makeText(this,"Introduce una cantidad válida",Toast.LENGTH_LONG).show();return@button}
            if(type=="CONSUMO" && service.text.toString().trim().isBlank()){Toast.makeText(this,"Indica el servicio o departamento",Toast.LENGTH_LONG).show();return@button}
            val id=ids[sp.selectedItemPosition]; val readable=db.readableDatabase.rawQuery("SELECT stock FROM articles WHERE id=?",arrayOf(id.toString()));readable.moveToFirst();val current=readable.getInt(0);readable.close()
            if(type!="ENTRADA" && q>current){Toast.makeText(this,"No hay existencias suficientes ($current uds.)",Toast.LENGTH_LONG).show();return@button}
            val delta=if(type=="ENTRADA")q else -q
            val writable=db.writableDatabase
            try {
                writable.beginTransaction()
                writable.execSQL("UPDATE articles SET stock=stock+? WHERE id=?",arrayOf(delta,id))
                val v=ContentValues().apply{put("article_id",id);put("type",type);put("qty",q);put("service",service.text.toString().trim());put("note",note.text.toString().trim());put("date",SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date()))}
                writable.insertOrThrow("movements",null,v)
                writable.setTransactionSuccessful()
            } catch(e:Exception) {
                Toast.makeText(this,"No se pudo guardar el movimiento: ${e.message}",Toast.LENGTH_LONG).show()
                return@button
            } finally {
                writable.endTransaction()
            }
            Toast.makeText(this,"Movimiento guardado",Toast.LENGTH_LONG).show();showHome()
        }
        button("Volver"){showHome()}
    }
    private fun history() {
        base("Historial (últimos 5 años)")
        val cur=db.readableDatabase.rawQuery("SELECT a.name,m.type,m.qty,m.service,m.date FROM movements m JOIN articles a ON a.id=m.article_id WHERE substr(m.date,1,10) >= date('now','-5 years') ORDER BY m.id DESC",null)
        var any=false
        while(cur.moveToNext()){any=true;msg("${cur.getString(4)} · ${cur.getString(1)} · ${cur.getString(0)} · ${cur.getInt(2)} uds. · ${cur.getString(3)?: ""}")}
        cur.close();if(!any)msg("Todavía no hay movimientos.");button("Volver"){showHome()}
    }
    private fun exportBackup() {
        val intent = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(android.content.Intent.EXTRA_TITLE, "mi_almacen_copia.csv")
        }
        startActivityForResult(intent, 410)
    }
    private fun csv(value: String?): String {
        val v = (value ?: "").replace("\"", "\"\"").replace("\r", " ").replace("\n", " ")
        return "\"$v\""
    }
    override fun onActivityResult(requestCode:Int, resultCode:Int, data:android.content.Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==410 && resultCode==Activity.RESULT_OK && data?.data!=null) {
            try {
                val out=StringBuilder()
                out.append("REGISTRO;ID_ARTICULO;CODIGO;ARTICULO;STOCK_ACTUAL;STOCK_MINIMO;TIPO_MOVIMIENTO;CANTIDAD;SERVICIO;OBSERVACIONES;FECHA\n")
                val articles=db.readableDatabase.rawQuery("SELECT id,code,name,stock,minimum FROM articles ORDER BY id",null)
                while(articles.moveToNext()) {
                    out.append(listOf("ARTICULO",articles.getString(0),articles.getString(1),articles.getString(2),
                        articles.getString(3),articles.getString(4),"","","","","").joinToString(";") { csv(it) }).append("\n")
                }
                articles.close()
                val moves=db.readableDatabase.rawQuery(
                    "SELECT a.id,a.code,a.name,a.stock,a.minimum,m.type,m.qty,m.service,m.note,m.date FROM movements m JOIN articles a ON a.id=m.article_id ORDER BY m.id",null)
                while(moves.moveToNext()) {
                    out.append(listOf("MOVIMIENTO",moves.getString(0),moves.getString(1),moves.getString(2),
                        moves.getString(3),moves.getString(4),moves.getString(5),moves.getString(6),
                        moves.getString(7),moves.getString(8),moves.getString(9)).joinToString(";") { csv(it) }).append("\n")
                }
                moves.close()
                contentResolver.openOutputStream(data.data!!)?.use {
                    it.write(byteArrayOf(0xEF.toByte(),0xBB.toByte(),0xBF.toByte()))
                    it.write(out.toString().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this,"Copia de artículos e historial guardada",Toast.LENGTH_LONG).show()
            } catch(e:Exception) {
                Toast.makeText(this,"No se pudo guardar la copia: ${e.message}",Toast.LENGTH_LONG).show()
            }
        }
    }
    private fun lowStock() {
        base("Stock mínimo")
        val cur=db.readableDatabase.rawQuery("SELECT name,stock,minimum FROM articles WHERE stock<=minimum ORDER BY name",null)
        var any=false
        while(cur.moveToNext()){any=true;msg("⚠ ${cur.getString(0)}: ${cur.getInt(1)} uds. (mínimo ${cur.getInt(2)})")}
        cur.close();if(!any)msg("No hay artículos por debajo del mínimo.");button("Volver"){showHome()}
    }
}
