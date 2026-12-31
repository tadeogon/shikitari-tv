# Mando se prende desde afuera de la app (app_process), así que nadie lo nombra en el código: que no lo saque al achicar.
-keep class com.pachi.tv.Mando { public static void main(java.lang.String[]); }
